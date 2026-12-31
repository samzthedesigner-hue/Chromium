"""Restricted Python subset interpreter for Chromium.
User source is parsed into an AST and interpreted node-by-node. It is never passed to eval/exec.
Only curated standard-library imports are exposed; arbitrary imports, filesystem, process, socket, Java and Android access remain blocked.
"""
import ast
import math
import operator
import re
import statistics
import time

class _Break(Exception): pass
class _Continue(Exception): pass
class _Return(Exception):
    def __init__(self, value): self.value = value

class _SafeModule:
    def __init__(self, name, exports):
        self.name = name
        self.exports = exports

    def get(self, name):
        if name.startswith("_") or name not in self.exports:
            raise ValueError("Module member is not allowed: " + self.name + "." + name)
        return self.exports[name]


class _Runner:
    def __init__(self):
        self.env = {}
        self.output = []
        self.started = time.monotonic()
        self.steps = 0
        self.last = None
        self.functions = {}
        self.safe_functions = set()
        self.call_depth = 0
        self.builtins = {
            "abs": abs, "round": round, "min": min, "max": max, "sum": sum,
            "len": len, "sorted": sorted, "reversed": lambda x: list(reversed(x)),
            "all": all, "any": any, "str": str, "int": int, "float": float,
            "bool": bool, "list": list, "tuple": tuple, "dict": dict, "set": set,
            "range": self.safe_range, "enumerate": lambda x: list(enumerate(x)),
            "zip": lambda *x: list(zip(*x)), "divmod": divmod,
            "sqrt": math.sqrt, "sin": math.sin, "cos": math.cos, "tan": math.tan,
            "log": math.log, "floor": math.floor, "ceil": math.ceil,
            "mean": statistics.mean, "median": statistics.median,
            "stdev": statistics.stdev, "variance": statistics.variance,
            "pi": math.pi, "e": math.e,
        }
        import random as _random
        import json as _json
        self.modules = {
            "math": _SafeModule("math", {name: getattr(math, name) for name in (
                "sqrt","sin","cos","tan","log","log10","exp","floor","ceil","fabs",
                "factorial","gcd","degrees","radians","isfinite","isnan","pi","e","tau")}),
            "statistics": _SafeModule("statistics", {name: getattr(statistics, name) for name in (
                "mean","median","median_low","median_high","mode","multimode","stdev",
                "variance","pstdev","pvariance","harmonic_mean")}),
            "random": _SafeModule("random", {name: getattr(_random, name) for name in (
                "random","randint","randrange","uniform","choice","choices","sample","seed")}),
            "json": _SafeModule("json", {"dumps": _json.dumps, "loads": _json.loads}),
        }
        self.binary = {
            ast.Add: operator.add, ast.Sub: operator.sub, ast.Mult: operator.mul,
            ast.Div: operator.truediv, ast.FloorDiv: operator.floordiv,
            ast.Mod: operator.mod, ast.Pow: self.power,
        }
        self.compare = {
            ast.Eq: operator.eq, ast.NotEq: operator.ne, ast.Lt: operator.lt,
            ast.LtE: operator.le, ast.Gt: operator.gt, ast.GtE: operator.ge,
            ast.In: lambda a,b: a in b, ast.NotIn: lambda a,b: a not in b,
            ast.Is: operator.is_, ast.IsNot: operator.is_not,
        }

    def check(self):
        self.steps += 1
        if self.steps > 200000:
            raise RuntimeError("Instruction budget exceeded.")
        if time.monotonic() - self.started > 3.0:
            raise RuntimeError("Execution time limit exceeded (3 seconds).")

    def safe_range(self, *args):
        r = range(*args)
        if len(r) > 100000:
            raise ValueError("range is limited to 100,000 iterations.")
        return r

    def power(self, a, b):
        if isinstance(b, (int, float)) and abs(b) > 1000:
            raise ValueError("Exponent is too large.")
        return operator.pow(a, b)

    def checked(self, value):
        if isinstance(value, int) and value.bit_length() > 4096:
            raise ValueError("Integer result is too large.")
        if isinstance(value, str) and len(value) > 100000:
            raise ValueError("String result is too large.")
        if isinstance(value, (list, tuple, set, dict)) and len(value) > 10000:
            raise ValueError("Collection exceeds 10,000 items.")
        if isinstance(value, float) and not math.isfinite(value):
            raise ValueError("Non-finite numeric result is not allowed.")
        return value

    def expression(self, node):
        self.check()
        if isinstance(node, ast.Constant):
            if not isinstance(node.value, (str, int, float, bool, type(None))):
                raise ValueError("Unsupported literal type.")
            return self.checked(node.value)
        if isinstance(node, ast.Name):
            if node.id.startswith("_"):
                raise ValueError("Private names are blocked.")
            if node.id in self.builtins:
                return self.builtins[node.id]
            if node.id in self.env:
                return self.env[node.id]
            raise NameError("Name is not defined: " + node.id)
        if isinstance(node, ast.Attribute):
            owner = self.expression(node.value)
            if isinstance(owner, _SafeModule):
                return owner.get(node.attr)
            raise ValueError("Attribute access is blocked except for approved standard-library modules.")
        if isinstance(node, ast.List):
            return self.checked([self.expression(x) for x in node.elts])
        if isinstance(node, ast.Tuple):
            return self.checked(tuple(self.expression(x) for x in node.elts))
        if isinstance(node, ast.Set):
            return self.checked(set(self.expression(x) for x in node.elts))
        if isinstance(node, ast.Dict):
            return self.checked({self.expression(k): self.expression(v) for k,v in zip(node.keys,node.values)})
        if isinstance(node, ast.BinOp):
            fn = self.binary.get(type(node.op))
            if fn is None: raise ValueError("Operator is not allowed.")
            left, right = self.expression(node.left), self.expression(node.right)
            if isinstance(node.op, ast.Mult):
                if isinstance(left, (str, list, tuple)) and isinstance(right, int) and len(left) * max(0, right) > 100000:
                    raise ValueError("Repeated value exceeds the 100,000-item limit.")
                if isinstance(right, (str, list, tuple)) and isinstance(left, int) and len(right) * max(0, left) > 100000:
                    raise ValueError("Repeated value exceeds the 100,000-item limit.")
            return self.checked(fn(left, right))
        if isinstance(node, ast.UnaryOp):
            v = self.expression(node.operand)
            if isinstance(node.op, ast.UAdd): return self.checked(+v)
            if isinstance(node.op, ast.USub): return self.checked(-v)
            if isinstance(node.op, ast.Not): return not v
            raise ValueError("Unary operator is not allowed.")
        if isinstance(node, ast.BoolOp):
            if isinstance(node.op, ast.And):
                value = True
                for item in node.values:
                    value = self.expression(item)
                    if not value: return value
                return value
            value = False
            for item in node.values:
                value = self.expression(item)
                if value: return value
            return value
        if isinstance(node, ast.Compare):
            left = self.expression(node.left)
            for op, rhs_node in zip(node.ops, node.comparators):
                fn = self.compare.get(type(op))
                if fn is None: raise ValueError("Comparison is not allowed.")
                right = self.expression(rhs_node)
                if not fn(left, right): return False
                left = right
            return True
        if isinstance(node, ast.IfExp):
            return self.expression(node.body if self.expression(node.test) else node.orelse)
        if isinstance(node, ast.Subscript):
            return self.checked(self.expression(node.value)[self.expression(node.slice)])
        if isinstance(node, ast.Slice):
            return slice(self.expression(node.lower) if node.lower else None,
                         self.expression(node.upper) if node.upper else None,
                         self.expression(node.step) if node.step else None)
        if isinstance(node, ast.Call):
            if isinstance(node.func, ast.Name) and node.func.id in self.functions:
                if node.keywords: raise ValueError("User-defined functions accept positional arguments only.")
                return self.call_function(node.func.id, [self.expression(x) for x in node.args])
            if isinstance(node.func, ast.Attribute):
                owner = self.expression(node.func.value)
                if isinstance(owner, _SafeModule):
                    fn = owner.get(node.func.attr)
                    args = [self.expression(x) for x in node.args]
                    kwargs = {}
                    for kw in node.keywords:
                        if kw.arg is None: raise ValueError("Keyword unpacking is blocked.")
                        if owner.name == "json" and kw.arg in ("indent","sort_keys","ensure_ascii"):
                            kwargs[kw.arg] = self.expression(kw.value)
                        else:
                            raise ValueError("Keyword argument is not allowed for this module function.")
                    return self.checked(fn(*args, **kwargs))
                if node.keywords: raise ValueError("Safe collection methods accept positional arguments only.")
                return self.call_method(node.func, [self.expression(x) for x in node.args])
            if not isinstance(node.func, ast.Name) or node.func.id not in self.builtins and node.func.id not in self.safe_functions and node.func.id != "print":
                raise ValueError("Only approved built-ins, imported safe functions, user functions and safe collection methods can be called.")
            args = [self.expression(x) for x in node.args]
            kwargs = {}
            for kw in node.keywords:
                if kw.arg is None: raise ValueError("Keyword unpacking is blocked.")
                if node.func.id != "print" or kw.arg not in ("sep", "end"):
                    raise ValueError("This function does not accept keyword arguments.")
                kwargs[kw.arg] = self.expression(kw.value)
            if node.func.id == "print":
                self.output.append(kwargs.get("sep", " ").join(str(x) for x in args) + kwargs.get("end", "\n"))
                if sum(len(x) for x in self.output) > 50000:
                    raise ValueError("Output limit exceeded.")
                return None
            function = self.builtins[node.func.id] if node.func.id in self.builtins else self.env[node.func.id]
            return self.checked(function(*args, **kwargs))
        if isinstance(node, ast.ListComp):
            return self.checked(self.comprehension_values(node, lambda: self.expression(node.elt)))
        if isinstance(node, ast.SetComp):
            return self.checked(set(self.comprehension_values(node, lambda: self.expression(node.elt))))
        if isinstance(node, ast.DictComp):
            pairs = self.comprehension_values(node, lambda: (self.expression(node.key), self.expression(node.value)))
            return self.checked({key:value for key,value in pairs})
        if isinstance(node, ast.GeneratorExp):
            return self.checked(self.comprehension_values(node, lambda: self.expression(node.elt)))
        if isinstance(node, ast.JoinedStr):
            parts = []
            for value in node.values:
                if isinstance(value, ast.Constant): parts.append(str(value.value))
                elif isinstance(value, ast.FormattedValue):
                    v = self.expression(value.value)
                    if value.format_spec:
                        spec = self.expression(value.format_spec)
                        if len(spec) > 50 or any(int(width) > 50000 for width in re.findall(r"\d+", spec)):
                            raise ValueError("Formatted output width is too large.")
                        parts.append(self.checked(format(v, spec)))
                    else: parts.append(str(v))
                else: raise ValueError("Unsupported formatted string.")
            return self.checked("".join(parts))
        raise ValueError("Unsupported expression: " + type(node).__name__)

    def comprehension_values(self, node, emit):
        saved_env = self.env
        self.env = dict(saved_env)
        results = []
        def walk(index):
            if index == len(node.generators):
                results.append(emit())
                if len(results) > 10000:
                    raise ValueError("Comprehension exceeds 10,000 results.")
                return
            gen = node.generators[index]
            if gen.is_async:
                raise ValueError("Async comprehensions are blocked.")
            iterable = self.expression(gen.iter)
            if not hasattr(iterable, "__iter__") or len(iterable) > 100000:
                raise ValueError("Comprehension source must be a bounded iterable.")
            for item in iterable:
                self.assign_target(gen.target, item)
                if all(self.expression(condition) for condition in gen.ifs):
                    walk(index + 1)
        try:
            walk(0)
            return results
        finally:
            self.env = saved_env

    def call_function(self, name, values):
        params, defaults, body = self.functions[name]
        required = len(params) - len(defaults)
        if len(values) < required or len(values) > len(params):
            raise TypeError(name + " received the wrong number of arguments.")
        old_env = self.env
        local = dict(old_env)
        for i, value in enumerate(defaults):
            local[params[required + i]] = value
        for i, value in enumerate(values):
            local[params[i]] = self.checked(value)
        self.env = local
        self.call_depth += 1
        if self.call_depth > 20:
            self.call_depth -= 1
            self.env = old_env
            raise RuntimeError("Function recursion limit exceeded.")
        try:
            self.statements(body)
            return None
        except _Return as result:
            return self.checked(result.value)
        finally:
            self.call_depth -= 1
            self.env = old_env

    def call_method(self, node, args):
        obj = self.expression(node.value)
        name = node.attr
        if name.startswith("_"):
            raise ValueError("Private attributes are blocked.")
        if isinstance(obj, list):
            allowed = {
                "append": lambda: obj.append(args[0]),
                "extend": lambda: obj.extend(args[0]),
                "insert": lambda: obj.insert(args[0], args[1]),
                "pop": lambda: obj.pop(args[0] if args else -1),
                "sort": lambda: obj.sort(),
                "reverse": lambda: obj.reverse(),
                "count": lambda: obj.count(args[0]),
                "index": lambda: obj.index(args[0]),
            }
        elif isinstance(obj, dict):
            def update_dict():
                if not args or not isinstance(args[0], dict):
                    raise ValueError("dict.update accepts a dictionary only.")
                obj.update(args[0])
            allowed = {
                "get": lambda: obj.get(args[0], args[1] if len(args)>1 else None),
                "keys": lambda: list(obj.keys()),
                "values": lambda: list(obj.values()),
                "items": lambda: list(obj.items()),
                "pop": lambda: obj.pop(args[0]),
                "update": update_dict,
            }
        elif isinstance(obj, set):
            allowed = {
                "add": lambda: obj.add(args[0]),
                "discard": lambda: obj.discard(args[0]),
                "remove": lambda: obj.remove(args[0]),
                "union": lambda: obj.union(*args),
                "intersection": lambda: obj.intersection(*args),
                "difference": lambda: obj.difference(*args),
            }
        elif isinstance(obj, tuple):
            allowed = {"count": lambda: obj.count(args[0]), "index": lambda: obj.index(args[0])}
        elif isinstance(obj, str):
            allowed = {
                "upper": lambda: obj.upper(), "lower": lambda: obj.lower(),
                "title": lambda: obj.title(), "strip": lambda: obj.strip(),
                "lstrip": lambda: obj.lstrip(), "rstrip": lambda: obj.rstrip(),
                "split": lambda: obj.split(args[0] if args else None),
                "replace": lambda: obj.replace(args[0],args[1],args[2] if len(args)>2 else -1),
                "startswith": lambda: obj.startswith(args[0]),
                "endswith": lambda: obj.endswith(args[0]),
                "find": lambda: obj.find(args[0]), "count": lambda: obj.count(args[0]),
                "join": lambda: obj.join(args[0]),
            }
        else:
            raise ValueError("Method calls are allowed only on basic collections and strings.")
        if name not in allowed:
            raise ValueError("This collection method is not allowed: " + name)
        value=allowed[name]()
        self.checked(obj)
        return self.checked(value)

    def assign_target(self, target, value):
        if isinstance(target, ast.Name):
            if target.id.startswith("_"): raise ValueError("Private variable names are blocked.")
            self.env[target.id] = self.checked(value)
            return
        if isinstance(target, (ast.Tuple, ast.List)):
            if not isinstance(value, (tuple, list)) or len(target.elts) != len(value):
                raise ValueError("Unpacking requires a sequence with the same number of values.")
            for child, item in zip(target.elts, value):
                self.assign_target(child, item)
            return
        raise ValueError("Only simple variables and sequence unpacking are supported.")

    def statements(self, nodes):
        for node in nodes:
            self.statement(node)

    def statement(self, node):
        self.check()
        if isinstance(node, ast.Import):
            for item in node.names:
                if item.name not in self.modules or "." in item.name:
                    raise ValueError("Import is not available in the safe Python sandbox: " + item.name)
                alias = item.asname or item.name
                if alias.startswith("_"): raise ValueError("Private import aliases are blocked.")
                self.env[alias] = self.modules[item.name]
        elif isinstance(node, ast.ImportFrom):
            if node.level != 0 or node.module not in self.modules:
                raise ValueError("Import is not available in the safe Python sandbox: " + str(node.module))
            module = self.modules[node.module]
            for item in node.names:
                if item.name == "*" or item.asname and item.asname.startswith("_"):
                    raise ValueError("Wildcard and private imports are blocked.")
                imported_name = item.asname or item.name
                self.env[imported_name] = module.get(item.name)
                self.safe_functions.add(imported_name)
        elif isinstance(node, ast.Expr):
            self.last = self.expression(node.value)
        elif isinstance(node, ast.Assign):
            if len(node.targets) != 1:
                raise ValueError("Chained assignment is not supported.")
            value = self.checked(self.expression(node.value))
            self.assign_target(node.targets[0], value)
            self.last = value
        elif isinstance(node, ast.AugAssign):
            if not isinstance(node.target, ast.Name): raise ValueError("Only simple variable updates are supported.")
            name = node.target.id
            if name not in self.env: raise NameError(name)
            fn = self.binary.get(type(node.op))
            if fn is None: raise ValueError("Operator is not allowed.")
            self.env[name] = self.checked(fn(self.env[name], self.expression(node.value)))
            self.last = self.env[name]
        elif isinstance(node, ast.If):
            self.statements(node.body if self.expression(node.test) else node.orelse)
        elif isinstance(node, ast.For):
            iterable = self.expression(node.iter)
            if not hasattr(iterable, "__iter__") or len(iterable) > 100000:
                raise ValueError("Loop source must be a bounded iterable.")
            broke = False
            for value in iterable:
                self.check(); self.assign_target(node.target, value)
                try: self.statements(node.body)
                except _Continue: continue
                except _Break: broke = True; break
            if not broke: self.statements(node.orelse)
        elif isinstance(node, ast.While):
            loops = 0
            while self.expression(node.test):
                self.check(); loops += 1
                if loops > 100000: raise RuntimeError("Loop iteration limit exceeded.")
                try: self.statements(node.body)
                except _Continue: continue
                except _Break: break
            else: self.statements(node.orelse)
        elif isinstance(node, ast.Break): raise _Break()
        elif isinstance(node, ast.Continue): raise _Continue()
        elif isinstance(node, ast.Pass): return
        elif isinstance(node, ast.Assert):
            if not self.expression(node.test):
                raise AssertionError(str(self.expression(node.msg)) if node.msg else "Assertion failed.")
        elif isinstance(node, ast.FunctionDef):
            if self.call_depth or node.name.startswith("_") or node.decorator_list:
                raise ValueError("Nested functions, private names and decorators are blocked.")
            if node.args.vararg or node.args.kwarg or node.args.kwonlyargs or node.args.posonlyargs:
                raise ValueError("Only ordinary positional function parameters are supported.")
            params=[a.arg for a in node.args.args]
            if any(p.startswith("_") for p in params): raise ValueError("Private parameter names are blocked.")
            defaults=[self.expression(x) for x in node.args.defaults]
            self.functions[node.name]=(params,defaults,node.body)
        elif isinstance(node, ast.Return):
            if self.call_depth==0: raise ValueError("return is only allowed inside a function.")
            raise _Return(self.expression(node.value) if node.value else None)
        else:
            raise ValueError("Unsupported statement: " + type(node).__name__)

def run(source):
    if not isinstance(source, str) or not source.strip():
        return "Provide Python source code."
    if len(source) > 100000:
        return "Source exceeds the 100 KB limit."
    try:
        tree = ast.parse(source, mode="exec")
        runner = _Runner()
        runner.statements(tree.body)
        output = "".join(runner.output)
        if output:
            return output[:50000]
        return "" if runner.last is None else str(runner.last)[:50000]
    except Exception as exc:
        return "Python sandbox error: " + str(exc)

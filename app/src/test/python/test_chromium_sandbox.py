import importlib.util
import pathlib
import unittest

SCRIPT = pathlib.Path(__file__).parents[2] / "main" / "python" / "chromium_sandbox.py"
spec = importlib.util.spec_from_file_location("chromium_sandbox", SCRIPT)
sandbox = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sandbox)

class PythonSandboxTests(unittest.TestCase):
    def test_arithmetic_and_print(self):
        self.assertEqual(sandbox.run("x = 6 * 7\nprint(x)"), "42\n")

    def test_loop_and_aggregate(self):
        self.assertEqual(sandbox.run("values = [1, 2, 3, 4]\nprint(sum(values))"), "10\n")

    def test_user_functions_and_collection_methods(self):
        source = "def square(n):\n    return n * n\nvalues = []\nfor n in range(4):\n    values.append(square(n))\nprint(values)"
        self.assertEqual(sandbox.run(source), "[0, 1, 4, 9]\n")

    def test_tuple_unpacking_and_enumerate(self):
        source = "total = 0\nfor i, value in enumerate([2, 3, 4]):\n    total += i * value\nprint(total)"
        self.assertEqual(sandbox.run(source), "11\n")

    def test_bounded_comprehensions(self):
        self.assertEqual(sandbox.run("print([x * x for x in range(4)])"), "[0, 1, 4, 9]\n")

    def test_recursive_user_function(self):
        source = "def factorial(n):\n    if n <= 1:\n        return 1\n    return n * factorial(n - 1)\nprint(factorial(5))"
        self.assertEqual(sandbox.run(source), "120\n")

    def test_safe_standard_library_imports(self):
        source = "import math\\nfrom statistics import mean\\nprint(round(math.sqrt(81) + mean([2, 4, 6]), 2))"
        self.assertEqual(sandbox.run(source), "13.0\\n")

    def test_safe_json_import(self):
        source = "import json\\ndata = json.loads('\\u007b\\\\"value\\\\u007c\\\\" : 7}')\\nprint(json.dumps(data))"
        self.assertIn('"value"', sandbox.run(source))
        self.assertIn("7", sandbox.run(source))

    def test_unsafe_import_is_blocked(self):
        self.assertIn("not available", sandbox.run("import os"))

    def test_attribute_access_is_blocked(self):
        self.assertIn("Unsupported expression", sandbox.run("print((1).__class__)"))

    def test_filesystem_calls_are_blocked(self):
        self.assertIn("Only approved built-ins", sandbox.run("open('secret.txt')"))

    def test_large_repeat_is_blocked(self):
        self.assertIn("100,000-item limit", sandbox.run("x = 'a' * 100000000"))

    def test_infinite_loop_is_stopped(self):
        result = sandbox.run("while True:\n    pass")
        self.assertTrue("time limit" in result.lower() or "instruction budget" in result.lower())

if __name__ == "__main__":
    unittest.main()

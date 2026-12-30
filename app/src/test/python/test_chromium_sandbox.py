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

    def test_import_is_blocked(self):
        self.assertIn("Unsupported statement", sandbox.run("import os"))

    def test_attribute_access_is_blocked(self):
        self.assertIn("Unsupported expression", sandbox.run("print((1).__class__)"))

    def test_filesystem_calls_are_blocked(self):
        self.assertIn("Only approved built-in functions", sandbox.run("open('secret.txt')"))

    def test_large_repeat_is_blocked(self):
        self.assertIn("100,000-item limit", sandbox.run("x = 'a' * 100000000"))

    def test_infinite_loop_is_stopped(self):
        self.assertIn("time limit", sandbox.run("while True:\n    pass"))

if __name__ == "__main__":
    unittest.main()

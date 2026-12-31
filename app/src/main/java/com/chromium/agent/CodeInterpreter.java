package com.chromium.agent;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.ContextFactory;
import org.mozilla.javascript.EvaluatorException;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
/** Restricted local Python AST interpreter and JavaScript sandbox; neither exposes filesystem, network, Java or Android APIs. */
        public final class CodeInterpreter {
    private CodeInterpreter() {
    }
    public static String runPython(android.content.Context context, String source) throws Exception {
        if (source == null || source.trim().isEmpty())throw new Exception("Provide Python source.");
        if (source.length()>100000)throw new Exception("Source exceeds the 100 KB limit.");
        synchronized(CodeInterpreter.class) {
            if (!Python.isStarted())Python.start(new AndroidPlatform(context.getApplicationContext()));
        }
        return Python.getInstance().getModule("chromium_sandbox").callAttr("run", source).toString();
    }
    public static String runJavaScript(String source) throws Exception {
        if (source == null || source.trim().isEmpty())throw new Exception(
                "Provide JavaScript source.");
        if (source.length()>100000)throw new Exception("Source exceeds the 100 KB limit.");
        final long deadline = System.nanoTime()+3_000_000_000L;
        final StringBuilder output = new StringBuilder();
        ContextFactory factory = new ContextFactory() {
            @Override protected void observeInstructionCount(Context cx, int count) {
                if (System.nanoTime()>deadline)throw new EvaluatorException(
                        "Execution time limit exceeded (3 seconds).");
            }
        };
        Context cx = factory.enterContext();
        try {
            cx.setOptimizationLevel(-1);
            cx.setInstructionObserverThreshold(10000);
            cx.setMaximumInterpreterStackDepth(100);
            cx.setClassShutter(className -> false);
            Scriptable scope = cx.initSafeStandardObjects();
            BaseFunction printFunction = new BaseFunction() {
                @Override public Object call(Context context, Scriptable scope, Scriptable thisObj,
                        Object[] args) {
                    for (int i = 0; i<args.length; i++) {
                        if (i>0)output.append(' ');
                        output.append(Context.toString(args[i]));
                        if (output.length()>50000)throw new EvaluatorException(
                                "Output limit exceeded (50 KB).");
                    }
                    output.append('\n');
                    if (output.length()>50000)throw new EvaluatorException(
                            "Output limit exceeded (50 KB).");
                    return Context.getUndefinedValue();
                }
            };
            printFunction.setParentScope(scope);
            printFunction.setPrototype(ScriptableObject.getFunctionPrototype(scope));
            ScriptableObject.putProperty(scope, "print", printFunction);
            Object result = cx.evaluateString(scope, source, "ChromiumSandbox", 1, null);
            String value = result == null || result == Context.getUndefinedValue() ? ""
                    :Context.toString(result);
            if (output.length() == 0 && !value.isEmpty())output.append(value);
            if (output.length()>50000)return output.substring(0, 50000)+"\n[output truncated]";
            return output.length() == 0 ? "Executed successfully (no output).":output.toString();
        } finally {
            Context.exit();
        }
    }
}

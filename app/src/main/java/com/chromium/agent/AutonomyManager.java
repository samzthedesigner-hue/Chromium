package com.chromium.agent;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.*;
/** User-controlled autonomy modes and scoped tool permission overrides. */
        public final class AutonomyManager {
    public static final String MANUAL = "manual", ASSISTED = "assisted", AUTONOMOUS = "autonomous",
            SCHEDULED = "scheduled";
    private final SharedPreferences prefs;
    public AutonomyManager(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences("chromium_autonomy",
                Context.MODE_PRIVATE);
    }
    public String mode() {
        String value = prefs.getString("mode", ASSISTED);
        return validMode(value) ? value:ASSISTED;
    }
    public void setMode(String value)throws Exception {
        if (!validMode(value))throw new Exception(
                "Choose Manual, Assisted, Autonomous or Scheduled mode.");
        prefs.edit().putString("mode", value).apply();
    }
    public boolean backgroundEnabled() {
        return !MANUAL.equals(mode());
    }
    public boolean backgroundAllowed(String permission) {
        return backgroundEnabled() && ("read".equals(permission) || "allow".equals(permission));
    }
    public String permission(String tool, String taskId, String project) {
        if (tool == null)return "confirm";
        String currentMode = mode();
        if (MANUAL.equals(currentMode)) {
            if ("deny".equals(get(nested("task_permissions", taskId), tool))
                    || "deny".equals(get(nested("project_permissions", project), tool))
                    || "deny".equals(getObject("tool_permissions", tool)))return "deny";
            if ("set_speech_voice".equals(tool))return "allow";
            if (isReadOnlyTool(tool))return "read";
            return "confirm";
        }
        if (tool.startsWith("mcp_") || tool.startsWith("adapter_"))return "inherit";
        String scoped = get(nested("task_permissions", taskId), tool);
        if (scoped != null)return scoped;
        scoped = get(nested("project_permissions", project), tool);
        if (scoped != null)return scoped;
        scoped = getObject("tool_permissions", tool);
        if (scoped != null)return scoped;
        if (isReadOnlyTool(tool))return "read";
        if ("set_speech_voice".equals(tool))return "allow";
        if ("write_file".equals(tool) || "library_import_workspace".equals(tool))return "allow";
        if ((AUTONOMOUS.equals(currentMode) || SCHEDULED.equals(currentMode))
                && ("library_create_folder".equals(tool) || "remember".equals(tool) || "save_image"
                .equals(tool)))return "allow";
        return "confirm";
    }
    public void setToolPermission(String tool, String permission)throws Exception {
        validate(tool, permission);
        JSONObject values = read("tool_permissions");
        values.put(tool, permission);
        write("tool_permissions", values);
    }
    public void setProjectPermission(String project, String tool, String permission)throws Exception {
        validateScope(project, "project");
        validate(tool, permission);
        JSONObject values = read("project_permissions");
        JSONObject scope = values.optJSONObject(project);
        if (scope == null)scope = new JSONObject();
        scope.put(tool, permission);
        values.put(project, scope);
        write("project_permissions", values);
    }
    public void setTaskPermission(String taskId, String tool, String permission)throws Exception {
        validateScope(taskId, "task ID");
        validate(tool, permission);
        JSONObject values = read("task_permissions");
        JSONObject scope = values.optJSONObject(taskId);
        if (scope == null)scope = new JSONObject();
        scope.put(tool, permission);
        values.put(taskId, scope);
        write("task_permissions", values);
    }
    public JSONObject toolOverrides()throws Exception {
        return read("tool_permissions");
    }
    public JSONObject projectOverrides()throws Exception {
        return read("project_permissions");
    }
    public JSONObject taskOverrides()throws Exception {
        return read("task_permissions");
    }
    public static boolean isReadOnlyTool(String name) {
        return Arrays.asList("memory_list", "list_speech_voices", "get_current_date", "get_current_time",
                "get_current_datetime", "list_files", "read_file", "fetch_url", "web_search",
                "image_search",
                "calculate", "run_code", "csv_summary", "csv_read", "xlsx_read", "json_query",
                "library_search", "ocr_file",
                "pdf_info", "analyze_media", "list_tasks", "list_library", "library_duplicates",
                "library_folders",
                "library_list_folder").contains(name);
    }
    private JSONObject nested(String key, String scope) {
        if (scope == null || scope.trim().isEmpty())return new JSONObject();
        try {
            return read(key).optJSONObject(scope);
        } catch (Exception e) {
            return null;
        }
    }
    private String get(JSONObject object, String tool) {
        return object == null ? null:object.optString(tool, null);
    }
    private String getObject(String key, String tool) {
        try {
            return read(key).optString(tool, null);
        } catch (Exception e) {
            return null;
        }
    }
    private JSONObject read(String key)throws Exception {
        return new JSONObject(prefs.getString(key, "{}"));
    }
    private void write(String key, JSONObject value) {
        prefs.edit().putString(key, value.toString()).apply();
    }
    private boolean validMode(String value) {
        return MANUAL.equals(value) || ASSISTED.equals(value) || AUTONOMOUS.equals(value) ||
                SCHEDULED.equals(value);
    }
    private void validate(String tool, String permission)throws Exception {
        if (tool == null || !tool.matches("[A-Za-z0-9_*.-]{1,80}"))throw new Exception(
                "Invalid tool name.");
        if (!"read".equals(permission) && !"confirm".equals(permission) && !"allow".equals(
                permission) && !"deny".equals(permission))throw new Exception(
                "Permission must be Read, Confirm, Allow or Deny.");
        if ("read".equals(permission) && !isReadOnlyTool(tool))throw new Exception((
                "Only known read-only local tools can receive Read permission" +
                " here. Configure adapter permissions in Plugins & adapters."));
    }
    private void validateScope(String value, String label)throws Exception {
        if (value == null || value.trim().isEmpty() || value.length()>80 || value.contains("/") ||
                value.contains("\\\\"))throw new Exception("Enter a valid "+label+".");
    }
}

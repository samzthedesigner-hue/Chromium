package com.chromium.agent;
import org.json.*;
import java.io.File;
import java.net.*;
/** Native app-side tools. Optional hosted Groq tools are deliberately not required here. */
        public class Tools {
    public interface Confirm {
        boolean ask(String what);
    }
    public interface VoiceControl {
        String listVoices();
        String setVoice(String voice);
    }
    private VoiceControl voiceControl;
    public void setVoiceControl(VoiceControl control) {
        voiceControl = control;
    }
    private final Store store;
    private Confirm confirm;
    private final MemoryStore memory;
    private final LibraryStore library;
    private final boolean background;
    private final String taskId, project;
    private final ActivityLog activity;
    private final AutonomyManager autonomy;
    public Tools(Store s, Confirm c) {
        this(s, c, false, null, "");
    }
    public Tools(Store s, Confirm c, boolean background) {
        this(s, c, background, null, "");
    }
    public Tools(Store s, Confirm c, boolean background, String taskId, String project) {
        store = s;
        confirm = c;
        this.background = background;
        this.taskId = taskId == null ? "":taskId;
        this.project = project == null ? "":project;
        memory = new MemoryStore(s);
        library = new LibraryStore(s);
        ActivityLog log = null;
        try {
            log = new ActivityLog(s);
        } catch (Exception ignored) {
        }
        activity = log;
        autonomy = new AutonomyManager(s.context);
    }
    private static JSONObject def(String n, String d, String...args)throws Exception {
        JSONObject p = new JSONObject();
        JSONArray r = new JSONArray();
        for (String a:args) {
            p.put(a, new JSONObject().put("type", "string"));
            r.put(a);
        }
        return new JSONObject().put("type", "function").put("function", new JSONObject().put("name",
                n).put("description", d).put("parameters", new JSONObject().put("type", "object")
                .put("properties", p).put("required", r)));
    }
    private static JSONObject scheduleTaskDefinition()throws Exception {
        JSONObject properties = new JSONObject()
                .put("title", new JSONObject().put("type", "string").put("description",
                "Short task title"))
                .put("prompt", new JSONObject().put("type", "string").put("description",
                "Research objectives or task instructions"))
                .put("delay_hours", new JSONObject().put("type", "integer").put("description",
                "Hours before execution, from 0 to 43800"))
                .put("cadence", new JSONObject().put("type", "string").put("enum", new JSONArray()
                .put("once").put("daily").put("weekly").put("interval")))
                .put("interval_minutes", new JSONObject().put("type", "integer").put("minimum", 1)
                .put("maximum", 2628000).put("description",
                "Repeat interval in minutes when cadence is interval; minimum 1 minute."))
                .put("priority", new JSONObject().put("type", "string").put("enum", new JSONArray()
                .put("low").put("normal").put("high").put("urgent")))
                .put("depends_on", new JSONObject().put("type", "array").put("items", new JSONObject
                ().put("type", "string")).put("description",
                "Earlier task IDs that must complete first"))
                .put("project", new JSONObject().put("type", "string").put("description",
                "Optional project scope name"));
        JSONObject schema = new JSONObject().put("type", "object").put("properties", properties)
                .put("required", new JSONArray().put("title").put("prompt"));
        return new JSONObject().put("type", "function").put("function", new JSONObject()
                .put("name", "schedule_task").put("description", (
                "Queue a persistent task with priority, project scope, depend" +
                "encies and recurrence."))
                .put("parameters", schema));
    }
    public void addDefs(JSONArray a)throws Exception {
        if (voiceControl != null) {
            a.put(def("list_speech_voices", "List the bundled voice and Android voices currently available on this device."));
            a.put(def("set_speech_voice", "Switch Chromium's spoken reply voice. Use bundled_joe for the bundled offline American male voice, android for the Android system default, or an exact Android voice ID returned by list_speech_voices. The selection is saved in app settings.", "voice"));
        }
        a.put(def("get_current_date", "Get the device's current local calendar date and timezone."));
        a.put(def("get_current_time", "Get the device's current local time, timezone and UTC offset."));
        a.put(def("get_current_datetime", "Get the device's current local date and time with timezone and UTC offset."));
        a.put(def("remember", "Save a non-sensitive lasting user fact", "fact"));
        a.put(def("memory_list", "List saved persistent memory facts and their IDs"));
        a.put(def("memory_forget", "Forget one saved memory fact by its ID", "id"));
        a.put(def("memory_consolidate", "Remove exact duplicate facts from persistent memory"));
        a.put(def("list_files", "List workspace files"));
        a.put(def("read_file", "Read a workspace file", "name"));
        a.put(def("write_file", "Create or overwrite a workspace file", "name", "content"));
        a.put(def("append_file", "Append to a workspace file", "name", "content"));
        a.put(def("delete_file", "Delete a workspace file after confirmation", "name"));
        a.put(def("fetch_url", "Fetch a public HTTPS webpage or API", "url"));
        a.put(def("web_search", "Search the web using Chromium native search", "query"));
        a.put(def("image_search", ("Search Wikimedia Commons for reusable images and return sour" +
                "ce and license details"), "query"));
        a.put(def("save_image", ("Save a Wikimedia Commons image and its source/license attrib" +
                "ution into the persistent Library"), "image_url", "title", "source_page", "license",
                "artist"));
        a.put(def("calculate", "Evaluate a basic arithmetic expression safely", "expression"));
        a.put(def("run_code", ("Execute restricted local Python or JavaScript. Python runs i" +
                "n a whitelisted AST interpreter with no imports, attributes," +
                " filesystem, network, Java or Android access; JavaScript run" +
                "s in Rhino safe standard objects."), "language", "source"));
        a.put(def("csv_summary", "Run local statistics on a CSV Library file", "name", "column"));
        a.put(def("csv_read", "Read a CSV Library file as structured rows", "name"));
        a.put(def("xlsx_read", "Read a named worksheet from an XLSX Library file as structured rows",
                "name", "sheet"));
        a.put(def("xlsx_set_cell", ("Edit an existing XLSX cell while preserving embedded images;" +
                " value_type accepts text, number or blank"), "name", "sheet", "cell", "value",
                "value_type", "output_name"));
        a.put(csvEditDefinition());
        a.put(def("docx_replace_text", (
                "Replace text inside a DOCX document while preserving all oth" +
                "er package parts, including embedded images"), "name", "find", "replace"));
        a.put(def("json_query", "Read a value from a JSON Library file using a dotted path", "name",
                "path"));
        a.put(def("library_search", "Search reusable Library filenames and supported text", "query"));
        a.put(def("ocr_file", "Extract text from an image or PDF stored in the Library", "name"));
        a.put(def("pdf_info", "Inspect PDF page count, dimensions and rotation", "name"));
        a.put(def("pdf_rotate", ("Rotate one PDF page or all pages without rasterizing content" +
                "; page_index -1 means all pages and degrees must be 90, 180 " + "or 270"), "name",
                "page_index", "degrees", "output_name"));
        a.put(def("pdf_merge", "Merge two PDFs from the Library into a new PDF", "first_name",
                "second_name", "output_name"));
        a.put(def("pdf_add_text", ("Overlay text on a PDF page while preserving vector content; " +
                "x and y are points from the top-left and font_size is 6" + "\u201372 pt"), "name",
                "page_index", "text", "x", "y", "font_size", "output_name"));
        a.put(def("analyze_media", ("Analyze a Library image, transcribe audio with Android on-de" +
                "vice speech recognition, or inspect video frames and embedde" + "d audio"), "name"));
        a.put(scheduleTaskDefinition());
        a.put(def("list_tasks", "List queued and completed tasks"));
        a.put(def("cancel_task", "Cancel a queued task by ID", "id"));
        a.put(def("pause_task", "Pause a scheduled or running background task by ID", "id"));
        a.put(def("resume_task", "Resume a paused background task by ID", "id"));
        new PluginManager(store.context, store).addToolDefinitions(a);
        a.put(def("list_library", "List Library files"));
        a.put(def("library_duplicates", "Find duplicate Library files by SHA-256 checksum"));
        a.put(def("library_folders", "List virtual folders in the persistent Library"));
        a.put(def("library_import_workspace", (
                "Copy a workspace file into the persistent Library and index " +
                "it; output_name must be unique for background tasks"), "name", "output_name"));
        a.put(def("library_create_folder", (
                "Create a virtual folder or nested folder path in the persist" +
                "ent Library, such as Work/Research"), "name"));
        a.put(def("library_list_folder", (
                "List files in a Library folder; use an empty folder name for" + " the root"),
                "folder"));
        a.put(def("library_move_file", (
                "Move a Library file into a virtual folder path or back to th" +
                "e root; folder is the path or empty string"), "name", "folder"));
        a.put(def("library_dedupe", ("Remove duplicate Library copies after keeping one file from "
                + "each checksum group")));
    }
    private static JSONObject csvEditDefinition()throws Exception {
        JSONObject properties = new JSONObject()
                .put("name", new JSONObject().put("type", "string").put("description",
                "CSV filename in Library"))
                .put("operation", new JSONObject().put("type", "string").put("enum", new JSONArray()
                .put("set_cell").put("add_row").put("delete_row").put("rename_column")))
                .put("row_index", new JSONObject().put("type", "integer").put("description",
                "Zero-based row index; row 0 is the protected header"))
                .put("column", new JSONObject().put("type", "string").put("description",
                "Column header or zero-based column index"))
                .put("value", new JSONObject().put("type", "string").put("description",
                "New cell value or column name"))
                .put("row_json", new JSONObject().put("type", "string").put("description",
                "JSON array of cell strings for add_row"));
        return new JSONObject().put("type", "function").put("function", new JSONObject().put("name",
                "csv_edit")
                .put("description", ("Edit a CSV Library file. Operations: set_cell, add_row, dele"
                + "te_row, rename_column. Every edit is confirmed before saving" + "."))
                .put("parameters", new JSONObject().put("type", "object").put("properties",
                properties).put("required", new JSONArray().put("name").put("operation"))));
    }
    public String run(String name, String raw) {
        if (background && taskId != null && !taskId.isEmpty()) try {
            File taskFile = store.safe(store.tasks, taskId + ".json");
            if (taskFile.isFile() && "waiting".equals(
                    new JSONObject(Store.read(taskFile)).optString("state")))
                return "Approval is pending. Stop using tools and tell the user to review the task and approve the required action.";
        } catch (Exception ignored) {}
        String resource = "", summary = "";
        try {
            JSONObject args = new JSONObject(raw == null || raw.isEmpty() ? "{}":raw);
            resource = args.optString("name", args.optString("url", args.optString("id",
                    args.optString("title", ""))));
            if (resource.startsWith("https://")) {
                try {
                    java.net.URL u = new java.net.URL(resource);
                    resource = u.getHost();
                } catch (Exception ignored) {
                    resource = "remote endpoint";
                }
            }
            java.util.Iterator<String> keys = args.keys();
            StringBuilder fields = new StringBuilder();
            while (keys.hasNext()) {
                if (fields.length()>0)fields.append(",");
                fields.append(keys.next());
            }
            summary = "parameter names: "+fields;
        } catch (Exception ignored) {
        }
        String permission = autonomy.permission(name, taskId, project);
        boolean inherited = "inherit".equals(permission);
        if (!inherited && "deny".equals(permission)) {
            if (activity != null)activity.record(taskId, background ? "background-task":"chat",
                    "tool-blocked", name, summary, "denied");
            return "Blocked by the current autonomy permission for "+name+".";
        }
        if (background && "confirm".equals(permission)) {
            try {
                new TaskQueue(store.context, store, false).waitForApproval(taskId, name, summary);
                if (activity != null) activity.record(taskId, "background-task",
                        "tool-waiting-approval", name, summary, "waiting");
                return "APPROVAL_REQUIRED: This action needs your approval. The task has been paused safely; stop further actions and tell the user which permission must be approved in Chromium's Tasks and autonomy controls.";
            } catch (Exception approvalError) {
                return "Error: Could not save approval request: " + approvalError.getMessage();
            }
        }
        if (!inherited && background && !autonomy.backgroundAllowed(permission)) {
            if (activity != null)activity.record(taskId, "background-task", "tool-blocked", name,
                    summary, "denied");
            return ("Background action blocked by autonomy controls. Grant this t" +
                    "ool explicit Allow or Read permission, or use an approved re" + "ad-only tool.");
        }
        Confirm previous = confirm;
        if (!inherited && !background && "confirm".equals(permission)) {
            if (confirm == null || !confirm.ask("Autonomy mode "+autonomy.mode()+
                    " requires approval for "+name+".")) {
                if (activity != null)activity.record(taskId, "chat", "tool-blocked", name, summary,
                        "denied");
                return "User refused the action.";
            }
            confirm = prompt -> true;
        } else if (!inherited && "allow".equals(permission))confirm = prompt -> true;
        if (activity != null)activity.record(taskId, background ? "background-task":"chat",
                "tool-start", name, summary, "running");
        String result;
        try {
            result = runInternal(name, raw);
        } finally {
            confirm = previous;
        }
        String outcome = result != null && result.startsWith("Error:") ? "error":result != null && (
                result.startsWith("User refused") || result.startsWith("This ") && result.contains(
                "blocked")) ? "denied":"completed";
        if (activity != null)activity.record(taskId, background ? "background-task":"chat",
                "tool-finish", name, resource.isEmpty() ? summary:resource, outcome);
        return result;
    }
    private String currentDateTime(String mode) {
        java.util.Date now = new java.util.Date();
        java.util.TimeZone zone = java.util.TimeZone.getDefault();
        java.util.Locale locale = java.util.Locale.getDefault();
        java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("EEEE, d MMMM yyyy", locale);
        java.text.SimpleDateFormat time = new java.text.SimpleDateFormat("h:mm:ss a", locale);
        java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", locale);
        date.setTimeZone(zone);
        time.setTimeZone(zone);
        iso.setTimeZone(zone);
        String offset = iso.format(now);
        offset = offset.substring(offset.length() - 5);
        String zoneName = zone.getDisplayName(zone.inDaylightTime(now), java.util.TimeZone.SHORT, locale);
        JSONObject result = new JSONObject();
        try {
            result.put("date", date.format(now));
            result.put("time", time.format(now));
            result.put("timezone", zone.getID() + " (" + zoneName + ")");
            result.put("utc_offset", offset.substring(0, 3) + ":" + offset.substring(3));
            result.put("iso_8601_local", iso.format(now));
        } catch (Exception ignored) {}
        if ("date".equals(mode)) return result.optString("date") + " (" +
                result.optString("timezone") + ")";
        if ("time".equals(mode)) return result.optString("time") + " " +
                result.optString("timezone") + ", UTC" + result.optString("utc_offset");
        return result.toString();
    }
    private String runInternal(String name, String raw) {
        try {
            JSONObject a = new JSONObject(raw == null || raw.isEmpty() ? "{}":raw);
            if (name.equals("get_current_date")) return currentDateTime("date");
            if (name.equals("get_current_time")) return currentDateTime("time");
            if (name.equals("get_current_datetime")) return currentDateTime("datetime");
            if (name.equals("list_speech_voices")) {
                return voiceControl == null ? "Voice switching is available only in an active foreground chat.":
                        voiceControl.listVoices();
            }
            if (name.equals("set_speech_voice")) {
                return voiceControl == null ? "Voice switching is available only in an active foreground chat.":
                        voiceControl.setVoice(a.optString("voice", ""));
            }
            if (name.equals("remember")) {
                memory.remember(a.getString("fact"), "agent");
                return "Saved to persistent memory.";
            }
            if (name.equals("memory_list"))return memory.list().toString(2);
            if (name.equals("memory_forget")) {
                String id = a.getString("id");
                boolean found = false;
                JSONArray facts = memory.list();
                for (int i = 0; i<facts.length(); i++)if (id.equals(facts.getJSONObject(i).optString
                        ("id")))found = true;
                if (!found)return "Memory item not found.";
                memory.forget(id);
                return "Removed the requested persistent memory item.";
            }
            if (name.equals("memory_consolidate"))return "Removed "+memory.consolidate()+
                    " duplicate memory fact(s).";
            if (name.equals("list_files")) {
                return names(store.files.listFiles());
            }
            if (name.equals("list_library")) {
                return names(library.list());
            }
            if (name.equals("library_duplicates"))return library.duplicateGroups().toString(2);
            if (name.equals("library_folders"))return library.folders().toString(2);
            if (name.equals("library_import_workspace")) {
                File source = store.file(a.getString("name"));
                if (!source.isFile())return "Workspace file not found.";
                String targetName = a.getString("output_name").trim();
                if (targetName.isEmpty())targetName = source.getName();
                File target = store.safe(store.library, targetName);
                if (target.exists() && (background || confirm == null || !confirm.ask(
                        "Overwrite Library file "+targetName+"?")))return
                        "The Library target already exists; choose a new output_name.";
                String mime = java.net.URLConnection.guessContentTypeFromName(targetName);
                if (mime == null)mime = "application/octet-stream";
                try(java.io.FileInputStream input = new java.io.FileInputStream(source)) {
                    library.importFile(targetName, input, mime);
                }
                return "Imported and indexed "+targetName+" in the persistent Library.";
            }
            if (name.equals("library_create_folder"))return library.createFolder(a.getString("name"))
                    ? "Folder created.":"A folder with that name already exists.";
            if (name.equals("library_list_folder"))return names(library.listInFolder(a.optString(
                    "folder", "")));
            if (name.equals("library_move_file")) {
                if (confirm == null || !confirm.ask("Move "+a.getString("name")+
                        " to Library folder "+a.optString("folder", "(root)")+"?"))return
                        "User refused the Library move.";
                library.moveToFolder(a.getString("name"), a.optString("folder", ""));
                return "Library file moved.";
            }
            if (name.equals("library_dedupe")) {
                JSONArray duplicates = library.duplicateGroups();
                if (duplicates.length() == 0)return "No duplicate Library files found.";
                if (confirm == null || !confirm.ask((
                        "Remove duplicate Library copies? One copy of each identical " +
                        "file will be kept.")))return "User refused duplicate cleanup.";
                return "Removed "+library.removeDuplicates()+" duplicate file(s).";
            }
            if (name.equals("library_search"))return library.searchText(a.getString("query"), 5000);
            if (name.equals("ocr_file")) {
                String fileName = a.getString("name");
                String text = OcrProcessor.extract(store.context, store.safe(store.library, fileName));
                library.saveOcr(fileName, text);
                return text;
            }
            if (name.equals("pdf_info"))return PdfEditor.info(store.context, store.safe(
                    store.library, a.getString("name")));
            if (name.equals("pdf_rotate")) {
                if (confirm == null || !confirm.ask("Rotate PDF "+a.getString("name")+
                        " and save a new copy?"))return "User refused the PDF edit.";
                File output = PdfEditor.rotate(store.context, store.safe(store.library, a.getString(
                        "name")), Integer.parseInt(a.getString("page_index")), Integer.parseInt(
                        a.getString("degrees")));
                return savePdf(output, a.getString("output_name"), a.getString("name"));
            }
            if (name.equals("pdf_merge")) {
                if (confirm == null || !confirm.ask("Merge the selected PDFs and save a new copy?"))
                        return "User refused the PDF merge.";
                File output = PdfEditor.merge(store.context, store.safe(store.library, a.getString(
                        "first_name")), store.safe(store.library, a.getString("second_name")));
                return savePdf(output, a.getString("output_name"), a.getString("first_name"),
                        a.getString("second_name"));
            }
            if (name.equals("pdf_add_text")) {
                if (confirm == null || !confirm.ask("Add text to PDF "+a.getString("name")+
                        " and save a new copy?"))return "User refused the PDF edit.";
                File output = PdfEditor.addText(store.context, store.safe(store.library, a.getString
                        ("name")), Integer.parseInt(a.getString("page_index")), a.getString("text"),
                        Float.parseFloat(a.getString("x")), Float.parseFloat(a.getString("y")),
                        Float.parseFloat(a.getString("font_size")));
                return savePdf(output, a.getString("output_name"), a.getString("name"));
            }
            if (name.equals("analyze_media"))return MediaAnalyzer.analyze(store.context, store.safe(
                    store.library, a.getString("name")));
            if (name.equals("schedule_task")) {
                if (background)throw new Exception((
                        "A background research task cannot schedule nested tasks; sch" +
                        "edule follow-up work from the foreground task manager."));
                long hours = Long.parseLong(a.optString("delay_hours", "0"));
                if (hours<0 || hours>43800)throw new Exception(
                        "Task delay must be between 0 and 43,800 hours (five years).");
                JSONArray dependencies = a.optJSONArray("depends_on");
                if (dependencies == null)dependencies = new JSONArray();
                String cadence = a.optString("cadence", "once");
                long intervalMillis = a.optLong("interval_minutes", 0L)*60000L;
                if ("daily".equals(cadence))intervalMillis = 86400000L;
                if ("weekly".equals(cadence))intervalMillis = 604800000L;
                if ("interval".equals(cadence) && intervalMillis < 60000L)throw new Exception(
                        "For interval recurrence, provide interval_minutes of at least 1.");
                JSONObject t = new TaskQueue(store.context, store).enqueue(a.getString("title"),
                        a.getString("prompt"), System.currentTimeMillis()+hours*3600000L+5000,
                        cadence, a.optString("priority", "normal"), dependencies,
                        a.optString("project", ""), intervalMillis);
                return "Task queued: "+t.toString();
            }
            if (name.equals("list_tasks"))return new TaskQueue(store.context, store).list().toString
                    (2);
            if (name.equals("cancel_task")) {
                String id = a.getString("id");
                return new TaskQueue(store.context, store).remove(id) ?
                        "Task cancellation requested.":"Task not found.";
            }
            if (name.equals("pause_task"))return new TaskQueue(store.context, store).pause(
                    a.getString("id")) ? "Task paused.":
                    "Task could not be paused; it may already be completed or cancelled.";
            if (name.equals("resume_task"))return new TaskQueue(store.context, store).resume(
                    a.getString("id")) ? "Task resumed.":
                    "Task could not be resumed; it may not be paused.";
            if (name.startsWith("mcp_")) {
                PluginManager manager = new PluginManager(store.context, store);
                String permission = manager.permissionForTool(name);
                if ("deny".equals(permission))return
                        "This MCP tool is blocked by its permission setting.";
                if (background && !"read".equals(permission))return (
                        "Background research can use only MCP tools explicitly grante" +
                        "d read permission.");
                if (!background && "confirm".equals(permission) && (confirm == null || !confirm.ask(
                        "Allow this MCP tool to run: "+name+"?")))return
                        "User refused the MCP tool action.";
                return manager.invokeTool(name, a, background);
            }
            if (name.startsWith("adapter_")) {
                PluginManager manager = new PluginManager(store.context, store);
                String permission = manager.permissionForAction(name);
                if ("deny".equals(permission))return
                        "This adapter action is blocked by its permission setting.";
                if (background && !"read".equals(permission))return (
                        "Background research can use only adapter actions explicitly " +
                        "granted read permission.");
                if (!background && "confirm".equals(permission) && (confirm == null || !confirm.ask(
                        "Allow this installed adapter to perform the requested action?")))return
                        "User refused the adapter action.";
                return manager.invokeTool(name, a, background);
            }
            if (name.equals("fetch_url"))return fetch(a.getString("url"));
            if (name.equals("web_search"))return NativeResearch.search(a.getString("query"));
            if (name.equals("image_search"))return ImageSearch.search(a.getString("query"));
            if (name.equals("save_image"))return ImageSearch.save(store.context, library,
                    a.getString("image_url"), a.getString("title"), a.optString("source_page"),
                    a.optString("license"), a.optString("artist"));
            if (name.equals("calculate"))return String.valueOf(Calculator.eval(a.getString(
                    "expression")));
            if (name.equals("run_code")) {
                String language = a.optString("language", "javascript");
                if ("python".equalsIgnoreCase(language) || "py".equalsIgnoreCase(language))return
                        CodeInterpreter.runPython(store.context, a.getString("source"));
                if ("javascript".equalsIgnoreCase(language) || "ecmascript".equalsIgnoreCase(
                        language) || "js".equalsIgnoreCase(language))return
                        CodeInterpreter.runJavaScript(a.getString("source"));
                return "Unsupported local interpreter language. Use python or javascript.";
            }
            if (name.equals("csv_summary"))return csvSummary(a.getString("name"), a.getString(
                    "column"));
            if (name.equals("csv_read"))return csvRead(a.getString("name"));
            if (name.equals("xlsx_read"))return XlsxEditor.readSheet(store.safe(store.library,
                    a.getString("name")), a.getString("sheet"));
            if (name.equals("xlsx_set_cell")) {
                if (confirm == null || !confirm.ask("Edit cell "+a.getString("cell")+" in "+
                        a.getString("name")+" and save a new workbook copy?"))return
                        "User refused the spreadsheet edit.";
                File output = XlsxEditor.setCell(store.context, store.safe(store.library,
                        a.getString("name")), a.getString("sheet"), a.getString("cell"), a.getString
                        ("value"), a.getString("value_type"));
                return saveXlsx(output, a.getString("output_name"), a.getString("name"));
            }
            if (name.equals("csv_edit"))return csvEdit(a);
            if (name.equals("docx_replace_text"))return docxReplaceText(a);
            if (name.equals("json_query"))return jsonQuery(a.getString("name"), a.getString("path"));
            File f = store.file(a.getString("name"));
            if (name.equals("read_file"))return f.exists() ? cut(Store.read(f)):"File not found";
            if (name.equals("append_file")) {
                if (background)throw new Exception((
                        "Append is disabled in background tasks because interrupted t" +
                        "ool calls may be replayed. Write a new uniquely named file i" + "nstead."));
                if (confirm == null || !confirm.ask("Append to "+f.getName()+"?"))return
                        "User refused.";
                if (f.exists() && f.length()>5*1024*1024)throw new Exception(
                        "Workspace append is limited to files under 5 MiB.");
                Store.write(f, a.getString("content"), true);
                return "Appended.";
            }
            if (name.equals("write_file")) {
                if (background && f.exists())return (
                        "Background tasks cannot overwrite workspace files; choose a " +
                        "new unique file name.");
                if (f.exists() && (confirm == null || !confirm.ask("Overwrite "+f.getName()+"?")))
                        return "User refused.";
                Store.write(f, a.getString("content"), false);
                return "Written.";
            }
            if (name.equals("delete_file")) {
                if (confirm == null || !confirm.ask("Delete "+f.getName()+"?"))return
                        "User refused.";
                return f.delete() ? "Deleted.":"Could not delete.";
            }
            return "Unknown tool.";
        } catch (Exception e) {
            return "Tool error: "+e.getMessage();
        }
    }
    private String saveXlsx(File output, String outputName, String sourceName)throws Exception {
        try {
            String name = outputName == null ? "edited.xlsx":outputName.trim();
            if (!name.toLowerCase(java.util.Locale.US).endsWith(".xlsx"))name += ".xlsx";
            if (name.equals(sourceName))throw new Exception((
                    "Choose a different output filename; the original workbook mu" +
                    "st remain unchanged."));
            File target = store.safe(store.library, name);
            if (target.exists() && (confirm == null || !confirm.ask(
                    "Overwrite existing Library workbook "+name+"?")))return
                    "User refused to overwrite the existing workbook.";
            try(java.io.FileInputStream input = new java.io.FileInputStream(output)) {
                library.importFile(name, input,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            }
            return "Saved edited workbook to Library as "+name+
                    ". The original workbook and embedded media were preserved.";
        } finally {
            if (output != null)output.delete();
        }
    }
    private String savePdf(File output, String outputName, String...sourceNames)throws Exception {
        try {
            String name = outputName == null ? "edited.pdf":outputName.trim();
            if (!name.toLowerCase(java.util.Locale.US).endsWith(".pdf"))name += ".pdf";
            File target = store.safe(store.library, name);
            for (String source:sourceNames)if (name.equals(source))throw new Exception((
                    "Choose a different output filename; the original PDF must re" +
                    "main unchanged."));
            if (target.exists() && (confirm == null || !confirm.ask(
                    "Overwrite existing Library PDF "+name+"?")))return
                    "User refused to overwrite the existing output PDF.";
            try(java.io.FileInputStream input = new java.io.FileInputStream(output)) {
                library.importFile(name, input, "application/pdf");
            }
            return "Saved edited PDF to Library as "+name+". The original file was preserved.";
        } finally {
            if (output != null)output.delete();
        }
    }
    private String csvSummary(String name, String column)throws Exception {
        java.util.List<java.util.List<String>> rows = parseCsv(Store.read(store.safe(store.library,
                name)));
        if (rows.size()<2)return "CSV has no data rows.";
        java.util.List<String> headers = rows.get(0);
        int index = columnIndex(headers, column);
        double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, sum = 0;
        int count = 0, bad = 0;
        for (int i = 1; i<rows.size(); i++) {
            java.util.List<String> row = rows.get(i);
            if (index >= row.size()) {
                bad++;
                continue;
            }
            try {
                double value = Double.parseDouble(row.get(index).trim().replace(",", ""));
                if (Double.isFinite(value)) {
                    min = Math.min(min, value);
                    max = Math.max(max, value);
                    sum += value;
                    count++;
                } else bad++;
            } catch (Exception e) {
                bad++;
            }
        }
        if (count == 0)return "No numeric values found in "+headers.get(index)+".";
        return "CSV column: "+headers.get(index)+"\nNumeric rows: "+count+"\nSkipped/non-numeric: "+
                bad+"\nMinimum: "+min+"\nMaximum: "+max+"\nAverage: "+(sum/count);
    }
    private String csvRead(String name)throws Exception {
        java.util.List<java.util.List<String>> rows = parseCsv(Store.read(store.safe(store.library,
                name)));
        JSONArray result = new JSONArray();
        int max = Math.min(rows.size(), 101);
        for (int i = 0; i<max; i++) {
            JSONArray row = new JSONArray();
            for (String cell:rows.get(i))row.put(cell);
            result.put(row);
        }
        return result.toString(2)+(rows.size()>max ? "\n[Showing first 100 data rows.]":"");
    }
    private String csvEdit(JSONObject args)throws Exception {
        String name = args.getString("name");
        File file = store.safe(store.library, name);
        if (!name.toLowerCase(java.util.Locale.US).endsWith(".csv"))throw new Exception(
                "Only CSV Library files can be edited by this tool.");
        java.util.List<java.util.List<String>> rows = parseCsv(Store.read(file));
        if (rows.isEmpty())throw new Exception("CSV file is empty.");
        String operation = args.getString("operation");
        int rowIndex = args.optInt("row_index", -1);
        if ("set_cell".equals(operation)) {
            if (rowIndex<1 || rowIndex >= rows.size())throw new Exception(
                    "row_index must identify an existing data row (1 or greater).");
            int column = columnIndex(rows.get(0), args.getString("column"));
            java.util.List<String> row = rows.get(rowIndex);
            while (row.size() <= column)row.add("");
            row.set(column, args.optString("value", ""));
        } else if ("add_row".equals(operation)) {
            JSONArray values = new JSONArray(args.getString("row_json"));
            if (values.length() != rows.get(0).size())throw new Exception(
                    "New row must contain exactly "+rows.get(0).size()+" cells.");
            java.util.ArrayList<String> row = new java.util.ArrayList<>();
            for (int i = 0; i<values.length(); i++)row.add(values.isNull(i) ? "":values.getString(i));
            rows.add(row);
        } else if ("delete_row".equals(operation)) {
            if (rowIndex<1 || rowIndex >= rows.size())throw new Exception(
                    "Only an existing data row can be deleted; the header is protected.");
            rows.remove(rowIndex);
        } else if ("rename_column".equals(operation)) {
            int column = columnIndex(rows.get(0), args.getString("column"));
            rows.get(0).set(column, args.getString("value"));
        } else throw new Exception("Unknown CSV operation.");
        if (confirm == null || !confirm.ask("Save changes to Library CSV file "+name+"?"))return
                "User refused the CSV edit.";
        String updated = encodeCsv(rows);
        library.importFile(name, new java.io.ByteArrayInputStream(updated.getBytes("UTF-8")),
                "text/csv");
        return "Updated "+name+" in the persistent Library.";
    }
    private int columnIndex(java.util.List<String> headers, String name)throws Exception {
        try {
            int i = Integer.parseInt(name);
            if (i >= 0 && i<headers.size())return i;
        } catch (Exception ignored) {
        }
        for (int i = 0; i<headers.size(); i++)if (headers.get(i).equalsIgnoreCase(name))return i;
        throw new Exception("CSV column not found. Headers: "+headers);
    }
    private java.util.List<java.util.List<String>> parseCsv(String csv)throws Exception {
        return CsvCodec.parse(csv);
    }
    private String encodeCsv(java.util.List<java.util.List<String>> rows) {
        return CsvCodec.encode(rows);
    }
    private String docxReplaceText(JSONObject args)throws Exception {
        String name = args.getString("name"), find = args.getString("find"), replacement =
                args.optString("replace", "");
        if (!name.toLowerCase(java.util.Locale.US).endsWith(".docx"))throw new Exception(
                "Only DOCX Library files can be edited by this operation.");
        if (find.isEmpty() || find.length()>10000 || replacement.length()>10000)throw new Exception(
                "Find and replacement text must be between 1 and 10,000 characters.");
        if (confirm == null || !confirm.ask("Replace text in "+name+(
                "? Text spanning Word formatting runs will be handled; images" +
                " and other package parts are preserved.")))return "User refused the document edit.";
        File source = store.safe(store.library, name), temp = File.createTempFile("chromium-docx-",
                ".docx", store.context.getCacheDir());
        try {
            int count = DocxEditor.replaceText(source, temp, find, replacement);
            if (count == 0)return "No matching text was found in the DOCX document.";
            try(java.io.FileInputStream input = new java.io.FileInputStream(temp)) {
                library.importFile(name, input, (
                        "application/vnd.openxmlformats-officedocument.wordprocessing" +
                        "ml.document"));
            }
            return "Replaced "+count+" occurrence(s) in "+name+(
                    ". Text across Word runs was handled; other DOCX package part" +
                    "s, including embedded images, were retained.");
        } finally {
            temp.delete();
        }
    }
    private String jsonQuery(String name, String path)throws Exception {
        JSONObject root = new JSONObject(Store.read(store.safe(store.library, name)));
        Object v = root;
        for (String part:path.split("\\.")) {
            if (v instanceof JSONObject)v = ((JSONObject)v).get(part);
            else if (v instanceof JSONArray)v = ((JSONArray)v).get(Integer.parseInt(part));
            else throw new Exception("Path does not resolve through an object or array");
        }
        return v instanceof JSONObject || v instanceof JSONArray ? v.toString():String.valueOf(v);
    }
    private static String names(File[] fs) {
        if (fs == null || fs.length == 0)return "No files.";
        StringBuilder b = new StringBuilder();
        for (File f:fs)b.append(f.getName()).append(" ( ").append(f.length()).append(" bytes)\n");
        return b.toString();
    }
    private static String cut(String s) {
        return s.length()>12000 ? s.substring(0, 12000)+"\n[truncated]":s;
    }
    private static boolean isPrivateHost(String host)throws Exception {
        if ("localhost".equalsIgnoreCase(host) || host.endsWith(".local"))return true;
        for (java.net.InetAddress a:java.net.InetAddress.getAllByName(host))if (a.isAnyLocalAddress()
                || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress())return
                true;
        return false;
    }
    private static String fetch(String u)throws Exception {
        URL url = new URL(u);
        if (!"https".equalsIgnoreCase(url.getProtocol()))return "Only HTTPS URLs are allowed.";
        if (isPrivateHost(url.getHost()))return "Private or local network hosts are blocked.";
        HttpURLConnection c = (HttpURLConnection)url.openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "ChromiumAndroid/3.0");
            int code = c.getResponseCode();
            if (code >= 300 && code<400)return
                    "Redirect blocked; inspect destination before following.";
            if (code >= 400)return "HTTP "+code;
            String s = Store.readStream(c.getInputStream(), 300000);
            s = s.replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>", " ").replaceAll("(?is)<[^>]+>",
                    " ").replaceAll("&nbsp;", " ").replaceAll("\\s+", " ");
            return cut(s);
        } finally {
            c.disconnect();
        }
    }
}

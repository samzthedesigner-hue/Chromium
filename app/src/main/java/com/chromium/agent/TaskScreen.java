package com.chromium.agent;
import android.app.*;
import android.content.*;
import android.speech.tts.TextToSpeech;
import java.util.Locale;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.util.concurrent.CountDownLatch;
abstract class TaskScreen extends LibraryScreen {
    void research() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText title = new EditText(this);
        title.setHint("Research title");
        EditText prompt = new EditText(this);
        prompt.setHint("Research objectives");
        EditText delay = new EditText(this);
        delay.setHint("Start after (hours)");
        delay.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        EditText project = new EditText(this);
        project.setHint("Project / workspace (optional)");
        EditText dependencies = new EditText(this);
        dependencies.setHint("Depends on task IDs (comma-separated, optional)");
        Spinner cadence = new Spinner(this);
        cadence.setAdapter(new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item, new String[] {
            "Once", "Repeat at a custom interval"
        }));
        EditText repeatEvery = new EditText(this);
        repeatEvery.setHint("Repeat every (e.g. 1)");
        repeatEvery.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        repeatEvery.setText("1");
        Spinner repeatUnit = new Spinner(this);
        repeatUnit.setAdapter(new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item, new String[] {
            "Minutes", "Hours", "Days", "Weeks"
        }));
        TextView repeatHint = new TextView(this);
        repeatHint.setText("Repeating tasks run again after each completed research cycle. Android may defer background work to save battery.");
        repeatHint.setTextColor(0xff9ca6b8);
        cadence.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                    int position, long id) {
                repeatEvery.setEnabled(position == 1);
                repeatUnit.setEnabled(position == 1);
                repeatHint.setVisibility(position == 1 ? View.VISIBLE : View.GONE);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        Spinner priority = new Spinner(this);
        priority.setAdapter(new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item, new String[] {
            "Normal priority", "Low priority", "High priority", "Urgent priority"
        }));
        box.addView(title);
        box.addView(prompt);
        box.addView(delay);
        box.addView(cadence);
        repeatEvery.setEnabled(false);
        repeatUnit.setEnabled(false);
        repeatHint.setVisibility(View.GONE);
        box.addView(repeatEvery);
        box.addView(repeatUnit);
        box.addView(repeatHint);
        box.addView(priority);
        box.addView(project);
        box.addView(dependencies);
        ScrollView scheduleScroll = new ScrollView(this);
        scheduleScroll.setFillViewport(true);
        scheduleScroll.addView(box);
        new AlertDialog.Builder(this).setTitle("Schedule research / task").setView(scheduleScroll)
                .setPositiveButton("Queue", (d, w) -> {
            try {
                long hours = delay.getText().length() == 0 ? 0:Long.parseLong(delay.getText()
                        .toString());
                if (hours<0 || hours>43800)throw new Exception(
                        "Start delay must be between now and five years from now.");
                String repeat = cadence.getSelectedItemPosition() == 1 ? "interval":"once";
                long intervalMillis = 0L;
                if ("interval".equals(repeat)) {
                    long amount = Long.parseLong(repeatEvery.getText().toString().trim());
                    if (amount < 1)throw new Exception("Repeat interval must be at least one.");
                    long multiplier = new long[] {60000L, 3600000L, 86400000L, 604800000L}
                            [repeatUnit.getSelectedItemPosition()];
                    if (amount > 157680000000L / multiplier)throw new Exception(
                            "Repeat interval cannot exceed five years.");
                    intervalMillis = amount * multiplier;
                }
                String[] priorities = {
                    "normal", "low", "high", "urgent"
                };
                String priorityValue = priorities[priority.getSelectedItemPosition()];
                JSONArray deps = new JSONArray();
                String rawDeps = dependencies.getText().toString().trim();
                if (!rawDeps.isEmpty())for (String dep:rawDeps.split(",")) {
                    String value = dep.trim();
                    if (!value.isEmpty())deps.put(value);
                }
                JSONObject task = tasks.enqueue(title.getText().toString(), prompt.getText()
                        .toString(),
                        System.currentTimeMillis()+Math.max(0, hours)*3600000L+5000, repeat,
                        priorityValue, deps, project.getText().toString().trim(), intervalMillis);
                status.setText("Task queued: "+task.optString("id")+" \u00b7 "+priorityValue);
                showTasks();
            } catch (Exception e) {
                status.setText(e.getMessage());
            }
        }).setNegativeButton("Cancel", null).show();
    }
    void showAutonomySettings() {
        AutonomyManager manager = new AutonomyManager(this);
        String[] options = {
            "Change autonomy mode", "Manage tool permissions", "Manage project permissions",
                    "Manage task permissions"
        };
        String message = "Current mode: "+manager.mode().toUpperCase(Locale.US)+(
                "\n\nManual: approve every tool action; unattended tasks paus" +
                "e.\nAssisted: safe research tools run automatically; consequ" +
                "ential actions require approval.\nAutonomous: explicitly all" +
                "owed actions can run unattended.\nScheduled: queued schedule" +
                "s run under the same scoped permissions.");
        new AlertDialog.Builder(this).setTitle("Autonomy controls").setMessage(message).setItems(
                options, (d, index) -> {
            if (index == 0)chooseAutonomyMode(manager);
            else if (index == 1)chooseToolPermission(manager);
            else if (index == 2)chooseProjectPermission(manager);
            else chooseTaskPermission(manager);
        }).setNegativeButton("Close", null).show();
    }
    void chooseAutonomyMode(AutonomyManager manager) {
        String[] labels = {
            "Manual", "Assisted", "Autonomous", "Scheduled"
        };
        String[] values = {
            AutonomyManager.MANUAL, AutonomyManager.ASSISTED, AutonomyManager.AUTONOMOUS,
                    AutonomyManager.SCHEDULED
        };
        new AlertDialog.Builder(this).setTitle("Choose autonomy mode").setSingleChoiceItems(labels,
                java.util.Arrays.asList(values).indexOf(manager.mode()), (d, index) -> {
            try {
                manager.setMode(values[index]);
                status.setText("Autonomy mode set to "+labels[index]+".");
                d.dismiss();
                if (!AutonomyManager.MANUAL.equals(values[index]))status.append(
                        " Resume tasks paused by Manual mode from the Tasks screen.");
            }
            catch (Exception e) {
                status.setText(e.getMessage());
            }
        }).setNegativeButton("Cancel", null).show();
    }
    void chooseToolPermission(AutonomyManager manager) {
        String[] tools = {
            "memory_list", "memory_consolidate", "list_files", "read_file", "write_file",
                    "append_file", "delete_file", "fetch_url", "web_search", "image_search",
                    "save_image", "calculate", "run_code", "csv_summary", "csv_read", "xlsx_read",
                    "xlsx_set_cell", "csv_edit", "docx_replace_text", "json_query", "library_search",
                    "ocr_file", "pdf_info", "pdf_rotate", "pdf_merge", "pdf_add_text",
                    "analyze_media", "schedule_task", "list_tasks", "cancel_task", "pause_task",
                    "resume_task", "list_library", "library_duplicates", "library_folders",
                    "library_import_workspace", "library_create_folder", "library_list_folder",
                    "library_move_file", "library_dedupe", "remember", "memory_forget"
        };
        new AlertDialog.Builder(this).setTitle("Choose a built-in tool").setItems(tools, (d, index)
                -> choosePermission(manager, "tool", "", tools[index])).setNegativeButton("Close",
                null).show();
    }
    void chooseProjectPermission(AutonomyManager manager) {
        EditText project = new EditText(this);
        project.setHint("Project name");
        new AlertDialog.Builder(this).setTitle("Project permissions").setView(project)
                .setPositiveButton("Next", (d, w) -> {
            String name = project.getText().toString().trim();
            if (name.isEmpty()) {
                status.setText("Enter a project name.");
                return;
            }
            chooseScopedTool(manager, "project", name);
        }).setNegativeButton("Cancel", null).show();
    }
    void chooseTaskPermission(AutonomyManager manager) {
        try {
            JSONArray list = tasks.list();
            String[] labels = new String[list.length()];
            for (int i = 0; i<list.length(); i++) {
                JSONObject t = list.getJSONObject(i);
                labels[i] = t.optString("title")+" \u00b7 "+t.optString("id");
            }
            new AlertDialog.Builder(this).setTitle("Choose a task").setItems(labels, (d, index) -> {
                try {
                    chooseScopedTool(manager, "task", list.getJSONObject(index).optString("id"));
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }).setNegativeButton("Close", null).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
    void chooseScopedTool(AutonomyManager manager, String scopeType, String scope) {
        EditText tool = new EditText(this);
        tool.setHint("Built-in tool name, e.g. web_search");
        new AlertDialog.Builder(this).setTitle(scopeType+" tool permission").setView(tool)
                .setPositiveButton("Next", (d, w) -> choosePermission(manager, scopeType, scope,
                tool.getText().toString().trim())).setNegativeButton("Cancel", null).show();
    }
    void choosePermission(AutonomyManager manager, String scopeType, String scope, String tool) {
        boolean readOnly = AutonomyManager.isReadOnlyTool(tool);
        String[] choices = readOnly ? new String[] {
            "Read (no approval)", "Confirm each use", "Allow automatically", "Deny"
        }
        :new String[] {
            "Confirm each use", "Allow automatically", "Deny"
        };
        new AlertDialog.Builder(this).setTitle(tool+" \u00b7 "+scopeType).setItems(choices, (d,
                index) -> {
            String permission = readOnly ? (index == 0 ? "read":index == 1 ? "confirm":index == 2 ?
                    "allow":"deny"):(index == 0 ? "confirm":index == 1 ? "allow":"deny");
            try {
                if ("tool".equals(scopeType))manager.setToolPermission(tool, permission);
                else if ("project".equals(scopeType))manager.setProjectPermission(scope, tool,
                        permission);
                else manager.setTaskPermission(scope, tool, permission);
                status.setText("Permission saved: "+scopeType+" "+scope+" \u00b7 "+tool+" = "+
                        permission);
            }
            catch (Exception e) {
                status.setText("Permission change rejected: "+e.getMessage());
            }
        }).setNegativeButton("Cancel", null).show();
    }
    void showActivityLog() {
        try {
            JSONArray events = new ActivityLog(store).recent(120);
            String[] rows = new String[events.length()];
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("MMM d HH:mm:ss",
                    Locale.getDefault());
            for (int i = 0; i<events.length(); i++) {
                JSONObject e = events.getJSONObject(i);
                rows[i] = fmt.format(new java.util.Date(e.optLong("at")))+" \u00b7 "+e.optString(
                        "actor")+" \u00b7 "+e.optString("event")+" \u00b7 "+e.optString("resource");
            }
            new AlertDialog.Builder(this).setTitle("Activity log \u00b7 "+events.length()+
                    " recent events").setItems(rows, (d, i) -> {
                try {
                    JSONObject event = events.getJSONObject(i);
                    new AlertDialog.Builder(this).setTitle(event.optString("event")).setMessage(
                            event.toString(2)).setPositiveButton("Close", null).show();
                } catch (Exception ignored) {
                }
            }).setNeutralButton("Clear log", (d, w) -> new AlertDialog.Builder(this).setMessage(
                    "Clear the saved activity history?").setPositiveButton("Clear", (x, y) -> {
                try {
                    new ActivityLog(store).clear();
                    status.setText("Activity log cleared.");
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }).setNegativeButton("Cancel", null).show()).setNegativeButton("Close", null).show();
        } catch (Exception e) {
            status.setText("Could not open activity log: "+e.getMessage());
        }
    }
    void showTasks() {
        try {
            JSONArray a = tasks.list();
            String[] rows = new String[a.length()];
            for (int i = 0; i<a.length(); i++) {
                JSONObject t = a.getJSONObject(i);
                rows[i] = t.optString("title")+" \u00b7 "+t.optString("priority", "normal")+
                        " \u00b7 "+t.optString("state")+" \u00b7 "+new java.util.Date(t.optLong(
                        "runAt"));
            }
            new AlertDialog.Builder(this).setTitle("Task queue").setItems(rows, (d, i) -> {
                try {
                    JSONObject t = a.getJSONObject(i);
                    JSONObject details = new JSONObject(t.toString());
                    details.remove("messages");
                    String id = t.optString("id"), state = t.optString("state");
                    boolean paused = "paused".equals(state) || "waiting".equals(state),
                            terminal = "completed".equals(state) || "cancelled".equals(state)
                                    || "failed".equals(state);
                    String control = terminal ? "Delete record":paused ? "Resume / approve task":"Pause task";
                    new AlertDialog.Builder(this).setTitle(t.optString("title")).setMessage(
                            details.toString(2)).setPositiveButton("Close", null).setNeutralButton(
                            control, (x, w) -> {
                        try {
                            if (terminal) {
                                tasks.remove(id);
                                status.setText("Task record deleted.");
                            } else if (paused) {
                                status.setText(tasks.resume(id) ? "Task resumed.":
                                        "Task could not be resumed.");
                            } else {
                                status.setText(tasks.pause(id) ? "Task paused.":
                                        "Task could not be paused.");
                            }
                            showTasks();
                        } catch (Exception e) {
                            status.setText(e.getMessage());
                        }
                    }).setNegativeButton(terminal ? "Done":"Cancel task", (x, w) -> {
                        if (!terminal)try {
                            tasks.remove(id);
                            status.setText("Task cancellation requested.");
                            showTasks();
                        } catch (Exception e) {
                            status.setText(e.getMessage());
                        }
                    }).show();
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }).setPositiveButton("Schedule task", (d, w) -> research()).setNegativeButton("Close",
                    null).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
    void manageRestActionPermissions(String id) {
        try {
            JSONObject manifest = new JSONObject(Store.read(store.safe(store.plugins, id+".json")));
            JSONArray actions = manifest.optJSONArray("actions");
            if (actions == null || actions.length() == 0) {
                status.setText("This adapter has no actions.");
                return;
            }
            String[] rows = new String[actions.length()];
            PluginManager manager = new PluginManager(this, store);
            for (int i = 0; i<actions.length(); i++) {
                JSONObject action = actions.getJSONObject(i);
                String name = action.optString("name");
                rows[i] = name+" \u00b7 "+manager.permissionForAction("adapter_"+id+"_"+name);
            }
            new AlertDialog.Builder(this).setTitle("Adapter action permissions").setItems(rows, (d,
                    index) -> {
                JSONObject action = actions.optJSONObject(index);
                if (action == null)return;
                String name = action.optString("name");
                boolean readOnly = "GET".equalsIgnoreCase(action.optString("method", "GET"));
                String[] choices = readOnly ? new String[] {
                    "Read-only background access", "Confirm every use", "Allow automatically",
                            "Deny"
                }
                :new String[] {
                    "Confirm every use", "Allow automatically", "Deny"
                };
                new AlertDialog.Builder(this).setTitle(name).setItems(choices, (x, choice) -> {
                    String permission = readOnly ? (choice == 0 ? "read":choice == 1 ? "confirm"
                            :choice == 2 ? "allow":"deny"):(choice == 0 ? "confirm":choice == 1 ?
                            "allow":"deny");
                    try {
                        manager.setActionPermission(id, name, permission);
                        status.setText("Permission updated for "+name+".");
                    }
                    catch (Exception e) {
                        status.setText("Permission change rejected: "+e.getMessage());
                    }
                }).setNegativeButton("Cancel", null).show();
            }).setNegativeButton("Close", null).show();
        } catch (Exception e) {
            status.setText("Could not load adapter permissions: "+e.getMessage());
        }
    }
    void manageMcpToolPermissions(String id) {
        try {
            JSONObject manifest = new JSONObject(Store.read(store.safe(store.plugins, id+".json")));
            JSONArray tools = manifest.optJSONArray("tools");
            if (tools == null || tools.length() == 0) {
                status.setText("Discover MCP tools before changing permissions.");
                return;
            }
            String[] rows = new String[tools.length()];
            for (int i = 0; i<tools.length(); i++) {
                JSONObject tool = tools.getJSONObject(i);
                rows[i] = tool.optString("name")+" \u2014 "+tool.optString("description", "");
            }
            new AlertDialog.Builder(this).setTitle("MCP tool permissions").setItems(rows, (d, index)
                    -> {
                JSONObject tool = tools.optJSONObject(index);
                if (tool == null)return;
                String toolName = tool.optString("name");
                JSONObject annotations = tool.optJSONObject("annotations");
                boolean readOnly = annotations != null && annotations.optBoolean("readOnlyHint",
                        false) && !annotations.optBoolean("destructiveHint", false);
                String[] choices = readOnly ? new String[] {
                    "Confirm every use", "Allow automatically", "Read-only background access",
                            "Deny"
                }
                :new String[] {
                    "Confirm every use", "Allow automatically", "Deny"
                };
                new AlertDialog.Builder(this).setTitle(toolName).setItems(choices, (x, choice) -> {
                    String permission = readOnly ? (choice == 0 ? "confirm":choice == 1 ? "allow"
                            :choice == 2 ? "read":"deny"):(choice == 0 ? "confirm":choice == 1 ?
                            "allow":"deny");
                    try {
                        new PluginManager(this, store).setToolPermission(id, toolName, permission);
                        status.setText("Permission updated for "+toolName+".");
                    }
                    catch (Exception e) {
                        status.setText("Permission change rejected: "+e.getMessage());
                    }
                }).setNegativeButton("Cancel", null).show();
            }).setNegativeButton("Close", null).show();
        } catch (Exception e) {
            status.setText("Could not load MCP permissions: "+e.getMessage());
        }
    }
    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[]
            grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 91) {
            if (grantResults.length>0 && grantResults[0] ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED)speech();
            else if (status != null)status.setText(
                    "Microphone permission was denied; dictation is unavailable.");
        }
    }
}

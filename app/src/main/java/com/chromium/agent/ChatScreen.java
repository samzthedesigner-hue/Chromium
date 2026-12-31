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
abstract class ChatScreen extends MainBase {
    void showDrawer() {
        if (drawer != null && drawer.isShowing()) {
            drawer.dismiss();
            return;
        }
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(18), dp(14), dp(14));
        panel.setBackgroundColor(0xff171b25);

        TextView heading = new TextView(this);
        heading.setText("CHROMIUM");
        heading.setTextColor(0xfff1f3f8);
        heading.setTextSize(19);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setPadding(dp(8), dp(4), dp(8), dp(2));
        panel.addView(heading);
        TextView sub = new TextView(this);
        sub.setText("Your workspace");
        sub.setTextColor(0xff9ca6b8);
        sub.setTextSize(12);
        sub.setPadding(dp(8), 0, dp(8), dp(12));
        panel.addView(sub);

        addDrawerSection(panel, "WORKSPACE",
                new String[][]{{"＋  New chat","New"},{"▤  Chats","Chats"},
                        {"▣  Library","Library"},{"⌕  Research","Research"},
                        {"◷  Tasks","Tasks"},{"▦  Projects","Projects"},{"≡  Activity log","Activity"}});
        addDrawerSection(panel, "TOOLS & CONTROL",
                new String[][]{{"⌘  Plugins & adapters","Plugins"},{"✧  Memory","Memory"},
                        {"▣  Vault","Vault"},{"⚙  Autonomy controls","Autonomy"},
                        {"▦  Storage","Storage"},{"⚙  Settings","Settings"}});
        addDrawerSection(panel, "APP",
                new String[][]{{"↻  Check for updates","Updates"},{"◖))  Stop speech","StopSpeech"}});

        ScrollView menu = new ScrollView(this);
        menu.setFillViewport(true);
        menu.addView(panel);
        int width = Math.min((int)(getResources().getDisplayMetrics().widthPixels*.88f), 360);
        drawer = new PopupWindow(menu, width, -1, true);
        drawer.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff171b25));
        drawer.setOutsideTouchable(true);
        drawer.setElevation(dp(18));
        drawer.setAnimationStyle(android.R.style.Animation_Activity);
        drawer.showAtLocation(root, Gravity.LEFT|Gravity.TOP, 0, 0);
    }

    private void addDrawerSection(LinearLayout panel, String title, String[][] entries) {
        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(0xff8995aa);
        label.setTextSize(10);
        label.setTypeface(null, android.graphics.Typeface.BOLD);
        label.setLetterSpacing(.08f);
        label.setPadding(dp(8), dp(14), dp(8), dp(6));
        panel.addView(label);

        for (int i=0; i<entries.length; i+=2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j=i; j<Math.min(i+2,entries.length); j++) {
                final String action=entries[j][1];
                TextView item = new TextView(this);
                item.setText(entries[j][0]);
                item.setTextColor(0xffe5e9f2);
                item.setTextSize(13);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setSingleLine(true);
                item.setEllipsize(android.text.TextUtils.TruncateAt.END);
                item.setPadding(dp(10), 0, dp(6), 0);
                item.setContentDescription(entries[j][0].replaceAll("^[^ ]+  ",""));
                android.graphics.drawable.GradientDrawable bg =
                        new android.graphics.drawable.GradientDrawable();
                bg.setColor(0xff222936);
                bg.setCornerRadius(dp(12));
                item.setBackground(bg);
                item.setOnClickListener(v -> {
                    if (drawer != null) drawer.dismiss();
                    if ("StopSpeech".equals(action)) stopSpeech();
                    else navigate(action);
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                row.addView(item, lp);
            }
            if (entries.length%2==1 && i+1>=entries.length) {
                View spacer = new View(this);
                row.addView(spacer,new LinearLayout.LayoutParams(0,dp(48),1));
            }
            panel.addView(row);
        }
    }

    int dp(float value) {
        return (int)(value * getResources().getDisplayMetrics().density + 0.5f);
    }

    void navigate(String s) {
        switch (s) {
            case "Storage": StorageScreen.show(this, store);
            break;
            case "Updates": UpdateManager.show(this);
            break;
            case"New":newChat();
            break;
            case"Chats":showChats();
            break;
            case"Library":showLibrary();
            break;
            case"Research":research();
            break;
            case"Tasks":showTasks();
            break;
            case"Projects":showProjects();
            break;
            case"Activity":showActivityLog();
            break;
            case"Autonomy":showAutonomySettings();
            break;
            case"Plugins":plugins();
            break;
            case"Memory":showMemory();
            break;
            case"Vault":vault();
            break;
            case"Settings":settings();
        }
    }
    void showProjects() {
        try {
            JSONArray all=tasks.list();
            java.util.TreeMap<String,Integer> counts=new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for(int i=0;i<all.length();i++) {
                JSONObject task=all.optJSONObject(i);
                if(task==null)continue;
                String project=task.optString("project","").trim();
                if(!project.isEmpty())counts.put(project,counts.containsKey(project)?counts.get(project)+1:1);
            }
            if(counts.isEmpty()) {
                new AlertDialog.Builder(this).setTitle("Projects")
                        .setMessage("No project workspaces yet. Create one by scheduling a task and entering a Project / workspace name.")
                        .setPositiveButton("Schedule project task",(d,w)->research())
                        .setNegativeButton("Close",null).show();
                return;
            }
            String[] names=counts.keySet().toArray(new String[0]);
            String[] rows=new String[names.length];
            for(int i=0;i<names.length;i++)rows[i]=names[i]+"  ·  "+counts.get(names[i])+" task(s)";
            new AlertDialog.Builder(this).setTitle("Projects · "+names.length)
                    .setItems(rows,(d,index)->showProjectTasks(names[index]))
                    .setPositiveButton("Schedule task",(d,w)->research())
                    .setNegativeButton("Close",null).show();
        } catch(Exception e) {
            status.setText("Could not load projects: "+e.getMessage());
        }
    }

    private void showProjectTasks(String project) {
        try {
            JSONArray all=tasks.list();
            java.util.ArrayList<JSONObject> matches=new java.util.ArrayList<>();
            for(int i=0;i<all.length();i++) {
                JSONObject task=all.optJSONObject(i);
                if(task!=null && project.equalsIgnoreCase(task.optString("project","").trim()))matches.add(task);
            }
            String[] rows=new String[matches.size()];
            for(int i=0;i<matches.size();i++) {
                JSONObject task=matches.get(i);
                rows[i]=task.optString("title")+"  ·  "+task.optString("state")+"  ·  "+task.optString("priority","normal");
            }
            new AlertDialog.Builder(this).setTitle(project+" · "+matches.size()+" task(s)")
                    .setItems(rows,(d,index)->showProjectTaskDetails(matches.get(index)))
                    .setPositiveButton("Schedule task",(d,w)->research())
                    .setNegativeButton("Back",(d,w)->showProjects()).show();
        } catch(Exception e) {
            status.setText("Could not open project: "+e.getMessage());
        }
    }

    private void showProjectTaskDetails(JSONObject task) {
        try {
            JSONObject details=new JSONObject(task.toString());
            details.remove("messages");
            new AlertDialog.Builder(this).setTitle(task.optString("title"))
                    .setMessage(details.toString(2)).setPositiveButton("Close",null).show();
        } catch(Exception e) {
            status.setText(e.getMessage());
        }
    }

    void bubble(String text, boolean user) {
        LinearLayout card = messageCard(user);
        renderRich(card, text);
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
    }
    void persistMessage(String role, String text) {
        try {
            history.put(new JSONObject().put("role", role).put("content", text));
            String title = "New conversation";
            for (int i = 0; i<history.length(); i++) {
                JSONObject item = history.optJSONObject(i);
                if (item != null && "user".equals(item.optString("role"))) {
                    title = item.optString("content", "New conversation");
                    break;
                }
            }
            title = title.length()>48 ? title.substring(0, 48):title;
            store.saveChat(chatId, new JSONObject().put("title", title).put("messages", history));
        } catch (Exception e) {
            status.setText("Chat save failed: "+e.getMessage());
        }
    }
    void renderRich(LinearLayout parent, String text) {
        String[] lines = text.split("\\n", -1);
        StringBuilder plain = new StringBuilder();
        for (int i = 0; i<lines.length; ) {
            String line = lines[i];
            if (line.trim().startsWith("```")) {
                flushPlain(parent, plain);
                String lang = line.trim().substring(3).trim();
                StringBuilder code = new StringBuilder();
                i++;
                while (i<lines.length && !lines[i].trim().startsWith("```")) {
                    code.append(lines[i++]).append("\n");
                }
                if (i<lines.length)i++;
                TextView label = new TextView(this);
                label.setText(lang.isEmpty() ? "Code":lang);
                label.setTextColor(0xff9ca6b8);
                label.setTextSize(11);
                parent.addView(label);
                if (lang.toLowerCase().startsWith("chart")) {
                    try {
                        parent.addView(new MiniChartView(this, code.toString()));
                    } catch (Exception ignored) {
                    }
                } else if (lang.equalsIgnoreCase("mermaid")) {
                    final String source = code.toString();
                    parent.addView(button("Copy diagram source", () -> {
                        ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(android.content.ClipData.newPlainText(
                                "Mermaid diagram", source));
                        status.setText("Diagram source copied");
                    }));
                    parent.addView(new MermaidFlowView(this, source), new LinearLayout.LayoutParams(
                            -1, -2));
                } else {
                    final String source = code.toString();
                    Button copy = button("Copy code", () -> {
                        ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE))
                                .setPrimaryClip(android.content.ClipData.newPlainText("Code", source));
                        status.setText("Code copied");
                    });
                    parent.addView(copy);
                    if (lang.equalsIgnoreCase("python") || lang.equalsIgnoreCase("python3") ||
                            lang.equalsIgnoreCase("py") || lang.equalsIgnoreCase("javascript") ||
                            lang.equalsIgnoreCase("js"))parent.addView(button("Run locally", () ->
                            new Thread(() -> {
                        try {
                            String result = (lang.equalsIgnoreCase("python") ||
                                    lang.equalsIgnoreCase("python3") || lang.equalsIgnoreCase("py"))
                                    ? CodeInterpreter.runPython(this, source)
                                    :CodeInterpreter.runJavaScript(source);
                            runOnUiThread(() -> bubble("Local execution output:\n"+result, false));
                        } catch (Exception e) {
                            runOnUiThread(() -> bubble("Local execution error: "+e.getMessage(),
                                    false));
                        }
                    }, "Chromium-Code-Runner").start()));
                    TextView block = new TextView(this);
                    block.setText(source);
                    block.setTextColor(0xffe8edf7);
                    block.setTextIsSelectable(true);
                    block.setTypeface(android.graphics.Typeface.MONOSPACE);
                    block.setPadding(12, 10, 12, 10);
                    block.setBackgroundColor(0xff252b38);
                    parent.addView(block);
                }
                continue;
            }
            if (line.trim().startsWith("|") && line.contains("|")) {
                flushPlain(parent, plain);
                java.util.ArrayList<String[]> tableRows = new java.util.ArrayList<>();
                int columnCount = 0;
                while (i<lines.length && lines[i].trim().startsWith("|") && lines[i].contains("|")) {
                    String row = lines[i++].trim();
                    String[] cells = row.replaceAll("^\\|", "").replaceAll("\\|$", "").split("\\|", -1);
                    boolean separator = cells.length > 0;
                    for (String value : cells) {
                        if (!value.trim().matches(":?-{2,}:?")) { separator = false; break; }
                    }
                    if (separator) continue;
                    for (int c=0;c<cells.length;c++) cells[c]=cells[c].trim();
                    tableRows.add(cells);
                    columnCount = Math.max(columnCount, cells.length);
                }
                if (!tableRows.isEmpty()) {
                    TableLayout table = new TableLayout(this);
                    table.setStretchAllColumns(true);
                    table.setShrinkAllColumns(false);
                    table.setPadding(dp(2), dp(2), dp(2), dp(2));
                    int minTableWidth = Math.max(getResources().getDisplayMetrics().widthPixels - dp(72),
                            columnCount * dp(116));
                    table.setMinimumWidth(minTableWidth);
                    for (int r=0;r<tableRows.size();r++) {
                        String[] cells=tableRows.get(r);
                        TableRow tr=new TableRow(this);
                        for (int c=0;c<columnCount;c++) {
                            TextView cell=new TextView(this);
                            cell.setText(c<cells.length ? cells[c] : "");
                            cell.setTextColor(0xffedf2fb);
                            cell.setTextSize(Math.max(12, prefs.getInt("size",16)-1));
                            cell.setGravity(Gravity.CENTER_VERTICAL);
                            cell.setMinWidth(dp(108));
                            cell.setPadding(dp(12),dp(10),dp(12),dp(10));
                            cell.setLineSpacing(dp(2),1.0f);
                            cell.setTextIsSelectable(true);
                            android.graphics.drawable.GradientDrawable cellBg =
                                    new android.graphics.drawable.GradientDrawable();
                            cellBg.setColor(r==0 ? 0xff26364d : (r%2==0 ? 0xff202a38 : 0xff1b2431));
                            cellBg.setCornerRadius(0);
                            cellBg.setStroke(dp(1),0xff3b4b62);
                            cell.setBackground(cellBg);
                            if(r==0) cell.setTypeface(null,android.graphics.Typeface.BOLD);
                            tr.addView(cell,new TableRow.LayoutParams(0,-2,1));
                        }
                        TableLayout.LayoutParams rowLp=new TableLayout.LayoutParams(-1,-2);
                        rowLp.setMargins(0,0,0,0);
                        table.addView(tr,rowLp);
                    }
                    HorizontalScrollView hs=new HorizontalScrollView(this);
                    hs.setHorizontalScrollBarEnabled(true);
                    hs.setFillViewport(false);
                    hs.addView(table,new HorizontalScrollView.LayoutParams(-2,-2));
                    parent.addView(hs,new LinearLayout.LayoutParams(-1,-2));
                }
                continue;
            }
            plain.append(line).append("\n");
            i++;
        }
        flushPlain(parent, plain);
    }
    void flushPlain(LinearLayout parent, StringBuilder plain) {
        if (plain.length() == 0)return;
        TextView t = new TextView(this);
        t.setText(Markdown.render(plain.toString()));
        t.setTextColor(0xfff1f3f8);
        t.setTextSize(prefs.getInt("size", 16));
        t.setTextIsSelectable(true);
        parent.addView(t);
        plain.setLength(0);
    }
    void newChat() {
        if (agent != null)return;
        history = new JSONArray();
        chatId = String.valueOf(System.currentTimeMillis());
        feed.removeAllViews();
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER);
        hero.setPadding(12, 48, 12, 48);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.chromium_icon);
        hero.addView(logo, new LinearLayout.LayoutParams(88, 88));
        TextView title = new TextView(this);
        title.setText("Chromium");
        title.setTextColor(0xfff1f3f8);
        title.setTextSize(25);
        title.setGravity(Gravity.CENTER);
        hero.addView(title);
        TextView subtitle = new TextView(this);
        subtitle.setText("Your assistant. Your tools. Your workspace.");
        subtitle.setTextColor(0xff9ca6b8);
        subtitle.setGravity(Gravity.CENTER);
        hero.addView(subtitle);
        feed.addView(hero, new LinearLayout.LayoutParams(-1, -2));
    }
    void add(String role, String text) {
        persistMessage(role, text);
        bubble(text, role.equals("user"));
    }
    private boolean handleLocalVoiceCommand(String text) {
        if (!(this instanceof VoiceScreen) || text == null)return false;
        String trimmed = text.trim();
        if (trimmed.matches("(?is).*(?:(?:list|show).*voices?|voices?.*(?:available|installed)).*")) {
            add("user", trimmed);
            add("assistant", ((VoiceScreen)this).listSpeechVoicesForAgent());
            status.setText("Available speech voices.");
            return true;
        }
        java.util.regex.Matcher explicit = java.util.regex.Pattern.compile(
                "(?i)^\\s*(?:please\\s+)?(?:switch|change|set|use)\\s+" +
                "(?:(?:the|my)\\s+)?(?:speech\\s+)?voice(?:\\s+(?:to|as))?\\s+(.+?)\\s*[.!?]*\\s*$")
                .matcher(trimmed);
        java.util.regex.Matcher simple = java.util.regex.Pattern.compile(
                "(?i)^\\s*(?:please\\s+)?(?:switch|change|set|use)\\s+(?:to\\s+)?" +
                "(?:the\\s+)?(?:bundled(?:\\s+American\\s+male)?(?:\\s+voice)?|" +
                "offline(?:\\s+voice)?|Joe(?:\\s+voice)?|Android(?:\\s+system)?(?:\\s+voice)?)\\s*[.!?]*\\s*$")
                .matcher(trimmed);
        String requested = explicit.matches() ? explicit.group(1) : simple.matches() ?
                trimmed.replaceFirst("(?i)^\\s*(?:please\\s+)?(?:switch|change|set|use)\\s+" +
                "(?:to\\s+)?", "").replaceFirst("(?i)^the\\s+", "").replaceFirst(
                "(?i)\\s+voice\\s*$", "") : null;
        if (requested == null || requested.trim().isEmpty())return false;
        add("user", trimmed);
        add("assistant", ((VoiceScreen)this).setSpeechVoiceFromAgent(requested.trim()));
        status.setText("Speech voice updated.");
        return true;
    }
    void send() {
        if (agent != null) {
            agent.cancel();
            status.setText("Stopping\u2026");
            return;
        }
        String text = input.getText().toString().trim();
        if (text.isEmpty() && pendingAttachments.isEmpty())return;
        if (pendingAttachments.isEmpty() && handleLocalVoiceCommand(text)) {
            input.setText("");
            return;
        }
        if (groqKey().isEmpty()) {
            settings();
            return;
        }
        if (importingCount>0) {
            status.setText("Wait for the selected files to finish importing.");
            return;
        }
        final java.util.ArrayList<String> attached = new java.util.ArrayList<>(pendingAttachments);
        pendingAttachments.clear();
        refreshAttachmentTray();
        input.setText("");
        String visible = text+(attached.isEmpty() ? "":"\\n[Attachments: "+
                android.text.TextUtils.join(", ", attached)+"]");
        add("user", visible);
        send.setText("Stop");
        Agent a = agent = new Agent();
        final LinearLayout streamingCard = messageCard(false);
        final TextView streamingText = new TextView(this);
        streamingText.setTextColor(0xfff1f3f8);
        streamingText.setTextSize(prefs.getInt("size", 16));
        streamingText.setTextIsSelectable(true);
        streamingCard.addView(streamingText);
        JSONArray snapshot;
        try {
            snapshot = new JSONArray(history.toString());
        } catch (org.json.JSONException e) {
            agent = null;
            send.setText("Send");
            status.setText("Could not prepare chat history: "+e.getMessage());
            return;
        }
        beginLiveSpeech();
        StringBuilder streamedRaw = new StringBuilder();
        Tools tool = new Tools(store, this::confirm);
        if (this instanceof VoiceScreen) {
            VoiceScreen voiceScreen = (VoiceScreen)this;
            tool.setVoiceControl(new Tools.VoiceControl() {
                @Override public String listVoices() {
                    return voiceScreen.listSpeechVoicesForAgent();
                }
                @Override public String setVoice(String voice) {
                    return voiceScreen.setSpeechVoiceFromAgent(voice);
                }
            });
        }
        new Thread(() -> {
            String answer;
            try {
                if (!attached.isEmpty()) {
                    StringBuilder context = new StringBuilder(text);
                    for (String fileName:attached) {
                        try {
                            File file = store.safe(store.library, fileName);
                            String lower = fileName.toLowerCase();
                            String extracted = (lower.endsWith(".png") || lower.endsWith(".jpg") ||
                                    lower.endsWith(".jpeg") || lower.endsWith(".webp") ||
                                    lower.endsWith(".pdf") || lower.endsWith(".mp4") ||
                                    lower.endsWith(".mkv") || lower.endsWith(".mov") ||
                                    lower.endsWith(".webm") ||
                                    lower.endsWith(".3gp") || lower.endsWith(".3gpp") ||
                                    lower.endsWith(".m4v") || lower.endsWith(".avi") ||
                                    lower.endsWith(".mp3") || lower.endsWith(".m4a") ||
                                    lower.endsWith(".aac") || lower.endsWith(".wav") ||
                                    lower.endsWith(".ogg") || lower.endsWith(".flac") ||
                                    lower.endsWith(".amr") || lower.endsWith(".oga") ||
                                    lower.endsWith(".opus") || lower.endsWith(".aiff") ||
                                    lower.endsWith(".aif") || lower.endsWith(".caf") ||
                                    lower.endsWith(".m4b"))
                                    ? MediaAnalyzer.analyze(this, file):library.readText(fileName);
                            context.append("\\n\\n[Attached file: ").append(fileName).append("]\\n")
                                    .append(extracted.length()>12000 ? extracted.substring(0, 12000)
                                    :extracted);
                        } catch (Exception ex) {
                            context.append("\\n[Attached file ").append(fileName).append(
                                    " could not be read: ").append(ex.getMessage()).append("]");
                        }
                    }
                    try {
                        JSONObject replacement = new JSONObject().put("role", "user").put("content",
                                context.toString());
                        snapshot.put(snapshot.length()-1, replacement);
                    } catch (org.json.JSONException jsonError) {
                        throw new IllegalStateException("Could not prepare attached-file context.",
                                jsonError);
                    }
                }
                answer = a.run(prefs, store, tool, snapshot, new Agent.Listener() {
                    @Override public void status(String value) {
                        runOnUiThread(() -> status.setText(value));
                    }
                    @Override public void token(String chunk) {
                        runOnUiThread(() -> {
                            streamedRaw.append(chunk);
                            streamingText.setText(normalizeAssistantFormatting(streamedRaw.toString()));
                            speakStreamToken(chunk);
                            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                        });
                    }
                });
            } catch (Exception e) {
                answer = a.cancelled ? "Stopped.":"Error: "+e.getMessage();
            }
            String result = answer;
            runOnUiThread(() -> {
                agent = null;
                send.setText("Send");
                status.setText("");
                finishLiveSpeech();
                finishStreaming(streamingCard, result);
            });
        }, "Chromium-Chat").start();
    }
    void showChats() {
        File[] fs = store.chatList();
        if (fs.length == 0) {
            new AlertDialog.Builder(this).setTitle("Saved chats")
                    .setMessage("No saved conversations yet.")
                    .setPositiveButton("Close", null).show();
            return;
        }
        String[] names = new String[fs.length];
        for (int i = 0; i < fs.length; i++) try {
            JSONObject saved = new JSONObject(Store.read(fs[i]));
            names[i] = saved.optString("title", fs[i].getName());
            if (names[i].trim().isEmpty()) names[i] = "Untitled conversation";
        } catch (Exception e) {
            names[i] = fs[i].getName();
        }
        ListView list = new ListView(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_1, names);
        list.setAdapter(adapter);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Conversations")
                .setView(list).setPositiveButton("Close", null).create();
        list.setOnItemClickListener((parent, view, position, id) -> {
            dialog.dismiss();
            openChat(fs[position]);
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            final File selected = fs[position];
            final String selectedName = names[position];
            new AlertDialog.Builder(this).setTitle(selectedName)
                    .setMessage("Delete this saved conversation?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete chat", (confirmDialog, which) -> {
                        try {
                            boolean deleted = store.deleteChat(selected);
                            if (!deleted) throw new IOException("The saved chat could not be deleted.");
                            if (selected.getName().equals(chatId + ".json")) newChat();
                            status.setText("Chat deleted.");
                            dialog.dismiss();
                            showChats();
                        } catch (Exception e) {
                            status.setText("Chat deletion failed: " + e.getMessage());
                        }
                    }).show();
            return true;
        });
        dialog.show();
    }
    void openChat(File f) {
        try {
            history = new JSONObject(Store.read(f)).getJSONArray("messages");
            chatId = f.getName().replace(".json", "");
            feed.removeAllViews();
            for (int i = 0; i<history.length(); i++) {
                JSONObject m = history.getJSONObject(i);
                bubble(m.optString("content"), m.optString("role").equals("user"));
            }
        } catch (Exception e) {
            status.setText("Could not open chat: "+e.getMessage());
        }
    }
}

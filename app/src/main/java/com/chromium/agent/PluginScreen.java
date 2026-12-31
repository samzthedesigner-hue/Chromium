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
abstract class PluginScreen extends TaskScreen {
    void plugins() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        EditText q = field(b, "Search plugins and adapters",
                "e.g. maps, calendar, project management");
        EditText u = field(b, "Install manifest URL (HTTPS JSON)", "");
        new AlertDialog.Builder(this).setTitle("Plugins & adapters").setView(b)
                .setPositiveButton("Search catalogue", (d, w) -> {
            String query = q.getText().toString();
            new Thread(() -> {
                try {
                    JSONArray results = new PluginManager(this, store).searchResults(query);
                    if (results.length() == 0) {
                        runOnUiThread(() -> new AlertDialog.Builder(this).setTitle(
                                "No plugin results").setMessage((
                                "No matching results were found. Try a more specific service " +
                                "or API name.")).setPositiveButton("Close", null).show());
                        return;
                    }
                    String[] rows = new String[results.length()];
                    for (int i = 0; i<results.length(); i++) {
                        JSONObject item = results.getJSONObject(i);
                        rows[i] = (item.optString("kind", "rest").equals("mcp") ? "MCP \u00b7 ":
                                "REST adapter \u00b7 ")+item.optString("title")+"\n"+item.optString(
                                "url");
                    }
                    runOnUiThread(() -> new AlertDialog.Builder(this).setTitle(
                            "Plugin catalogue \u00b7 select to install").setItems(rows, (x, index)
                            -> {
                        JSONObject item = results.optJSONObject(index);
                        if (item == null)return;
                        String url = item.optString("url"), title = item.optString("title"),
                                description = item.optString("description", "");
                        new AlertDialog.Builder(this).setTitle(title).setMessage(item.optString(
                                "description", "")+"\n\n"+("mcp".equals(item.optString("kind")) ?
                                "Remote MCP endpoint: "+url+(
                                "\nChromium connects using Streamable HTTP and does not downl" +
                                "oad server code."):"REST adapter manifest: "+url+(
                                "\nOnly install a trusted JSON manifest; adapter definitions " +
                                "cannot execute downloaded code.")))
                                .setPositiveButton("Install plugin", (a, z) -> new Thread(() -> {
                            try {
                                JSONObject installed = new PluginManager(this, store)
                                        .installFromSearchResult(item);
                                JSONArray available = "mcp".equals(installed.optString("kind")) ?
                                        installed.optJSONArray("tools"):installed.optJSONArray(
                                        "actions");
                                int count = available == null ? 0:available.length();
                                runOnUiThread(() -> status.setText("Installed plugin: "+
                                        installed.optString("name", installed.optString("id"))+
                                        " \u00b7 "+count+" "+("mcp".equals(installed.optString(
                                        "kind")) ? "tools":"actions")+(installed.has(
                                        "discoveryError") ?
                                        " \u00b7 bind Vault credentials and refresh tools":"")));
                            }
                            catch (Exception e) {
                                runOnUiThread(() -> status.setText("Install failed: "+e.getMessage()));
                            }
                        }).start())
                                .setNeutralButton("Copy URL", (a, z) -> {
                            ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE))
                                    .setPrimaryClip(android.content.ClipData.newPlainText(
                                    "Adapter manifest URL", url));
                            status.setText("Manifest URL copied.");
                        })
                                .setNegativeButton("Back", null).show();
                    }).setNegativeButton("Close", null).show());
                } catch (Exception e) {
                    runOnUiThread(() -> status.setText("Plugin search failed: "+e.getMessage()));
                }
            }).start();
        })
                .setNeutralButton("Install manifest", (d, w) -> {
            String manifestUrl = u.getText().toString().trim();
            new Thread(() -> {
                try {
                    JSONObject m = new PluginManager(this, store).install(manifestUrl);
                    runOnUiThread(() -> status.setText("Installed adapter: "+m.optString("name",
                            m.optString("id"))));
                }
                catch (Exception e) {
                    runOnUiThread(() -> status.setText("Install failed: "+e.getMessage()));
                }
            }).start();
        })
                .setNegativeButton("Installed adapters", (d, w) -> {
            try {
                JSONArray a = new PluginManager(this, store).installed();
                String[] names = new String[a.length()];
                for (int i = 0; i<a.length(); i++) {
                    JSONObject item = a.getJSONObject(i);
                    names[i] = (item.optBoolean("enabled", true) ? "\u25cf ":"\u25cb ")+
                            item.optString("name", item.optString("id"));
                }
                new AlertDialog.Builder(this).setTitle("Installed plugins & adapters").setItems(
                        names, (x, y) -> showAdapterOptions(a.optJSONObject(y))).setPositiveButton(
                        "Close", null).show();
            } catch (Exception e) {
                status.setText(e.getMessage());
            }
        }).show();
    }
    void showAdapterOptions(JSONObject adapter) {
        if (adapter == null)return;
        String id = adapter.optString("id"), bound = adapter.optString("credentialKey", "");
        boolean enabled = adapter.optBoolean("enabled", true), mcp = "mcp".equals(adapter.optString(
                "kind"));
        StringBuilder details = new StringBuilder(enabled ? "Enabled":"Disabled");
        details.append(bound.isEmpty() ? "\nNo legacy Vault credential bound":
                "\nLegacy Vault credential: "+bound);
        details.append("\nConnection: ").append(adapter.optString("connectionState", "installed"));
        if (mcp) {
            String endpoint = adapter.optString("url", "");
            try {
                details.append("\nRemote endpoint: ").append(new java.net.URL(endpoint).getHost());
            } catch (Exception ignored) {
            }
            JSONArray headers = adapter.optJSONArray("remoteHeaders");
            if (headers != null && headers.length()>0) {
                details.append("\nAuthentication headers:");
                for (int i = 0; i<headers.length(); i++) {
                    JSONObject h = headers.optJSONObject(i);
                    if (h != null)details.append("\n\u2022 ").append(h.optString("name", ""));
                }
            }
            JSONObject bindings = adapter.optJSONObject("credentialBindings");
            if (bindings != null) {
                java.util.Iterator<String> it = bindings.keys();
                while (it.hasNext()) {
                    String header = it.next();
                    details.append("\nBound ").append(header).append(": ").append(bindings.optString
                            (header));
                }
            }
        }
        JSONArray actions = mcp ? adapter.optJSONArray("tools"):adapter.optJSONArray("actions");
        if (actions != null) {
            details.append("\n\nAvailable ").append(mcp ? "MCP tools":"actions").append(":");
            for (int i = 0; i<actions.length(); i++) {
                JSONObject action = actions.optJSONObject(i);
                if (action != null) {
                    details.append("\n\u2022 ").append(action.optString("name"));
                    if (!mcp) {
                        details.append(" [").append(action.optString("method", "GET")).append("]");
                        try {
                            details.append(" \u2192 ").append(new java.net.URL(action.optString(
                                    "url")).getHost());
                        } catch (Exception ignored) {
                        }
                    }
                    details.append(" \u2014 ").append(action.optString("description", ""));
                }
            }
        }
        if (adapter.has("discoveryError"))details.append("\n\nDiscovery: ").append(adapter.optString
                ("discoveryError"));
        java.util.ArrayList<String> choices = new java.util.ArrayList<>();
        choices.add("Bind / change Vault credential");
        choices.add(enabled ? "Disable plugin":"Enable plugin");
        choices.add("Update plugin");
        if (mcp) {
            choices.add("Manage tool permissions");
            choices.add("Test connection / refresh tools");
        }
        else {
            choices.add("Test connection");
            choices.add("Manage action permissions");
        }
        choices.add("Remove plugin");
        new AlertDialog.Builder(this).setTitle(adapter.optString("name", id)).setMessage(
                details.toString()).setItems(choices.toArray(new String[0]), (d, w) -> {
            if (w == 0)bindAdapterCredential(id);
            else if (w == 1) {
                try {
                    new PluginManager(this, store).setEnabled(id, !enabled);
                    status.setText(enabled ? "Plugin disabled.":
                            "Plugin enabled. New chats will have its tools.");
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }
            else if (w == 2) {
                status.setText("Updating plugin\u2026");
                new Thread(() -> {
                    try {
                        JSONObject updated = new PluginManager(this, store).update(id);
                        runOnUiThread(() -> {
                            status.setText("Plugin updated.");
                            showAdapterOptions(updated);
                        });
                    } catch (Exception e) {
                        runOnUiThread(() -> status.setText("Plugin update failed: "+e.getMessage()));
                    }
                }, "Chromium-Plugin-Update").start();
            }
            else if (mcp && w == 3)manageMcpToolPermissions(id);
            else if (mcp && w == 4)testAdapterConnection(id);
            else if (!mcp && w == 3)testAdapterConnection(id);
            else if (!mcp && w == 4)manageRestActionPermissions(id);
            else new AlertDialog.Builder(this).setMessage("Remove plugin "+id+"?").setPositiveButton
                    ("Remove", (x, y) -> {
                try {
                    new PluginManager(this, store).remove(id);
                    status.setText("Plugin removed.");
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }).setNegativeButton("Cancel", null).show();
        }).setNegativeButton("Close", null).show();
    }
    void testAdapterConnection(String id) {
        status.setText("Testing plugin connection\u2026");
        new Thread(() -> {
            try {
                String result = new PluginManager(this, store).testConnection(id);
                runOnUiThread(() -> status.setText(result));
            } catch (Exception e) {
                runOnUiThread(() -> status.setText("Plugin connection failed: "+e.getMessage()));
            }
        }, "Chromium-Plugin-Test").start();
    }
    void bindAdapterCredential(String id) {
        String[] names = new VaultStore(this).names();
        if (names.length == 0) {
            status.setText("Save a credential in Vault before binding it to a plugin.");
            vault();
            return;
        }
        try {
            JSONObject manifest = new JSONObject(Store.read(store.safe(store.plugins, id+".json")));
            if ("mcp".equals(manifest.optString("kind"))) {
                JSONArray remoteHeaders = manifest.optJSONArray("remoteHeaders");
                java.util.ArrayList<String> headerNames = new java.util.ArrayList<>();
                if (remoteHeaders != null)for (int i = 0; i<remoteHeaders.length(); i++) {
                    JSONObject h = remoteHeaders.optJSONObject(i);
                    if (h != null) {
                        String header = h.optString("name", "").trim();
                        if (McpClient.isSafeCredentialHeader(header) && !headerNames.contains(header))
                                headerNames.add(header);
                    }
                }
                if (headerNames.isEmpty())headerNames.add("Authorization");
                String[] headers = headerNames.toArray(new String[0]);
                new AlertDialog.Builder(this).setTitle("Choose authentication header").setItems(
                        headers, (d, headerIndex) ->
                        new AlertDialog.Builder(this).setTitle("Choose Vault credential for "+
                        headers[headerIndex]).setItems(names, (x, credentialIndex) ->
                        new AlertDialog.Builder(this).setMessage("Bind the encrypted Vault entry "+
                        names[credentialIndex]+" to "+headers[headerIndex]+"?")
                        .setPositiveButton("Bind", (a, z) -> {
                    PluginManager manager = new PluginManager(this, store);
                    try {
                        manager.bindMcpCredential(id, headers[headerIndex], names[credentialIndex]);
                        status.setText("MCP credential bound. Discovering tools\u2026");
                    }
                    catch (Exception e) {
                        status.setText("Could not bind MCP credential: "+e.getMessage());
                        return;
                    }
                    new Thread(() -> {
                        try {
                            JSONObject refreshed = manager.refreshMcpTools(id);
                            runOnUiThread(() -> status.setText("Connected \u00b7 discovered "+
                                    refreshed.optJSONArray("tools").length()+" MCP tools."));
                        }
                        catch (Exception e) {
                            runOnUiThread(() -> status.setText(
                                    "Credential saved; connection failed: "+e.getMessage()));
                        }
                    }, "Chromium-MCP-Discovery").start();
                }).setNegativeButton("Cancel", null).show()
                        ).setNegativeButton("Cancel", null).show()
                        ).setNegativeButton("Cancel", null).show();
                return;
            }
        } catch (Exception e) {
            status.setText("Could not inspect plugin credentials: "+e.getMessage());
            return;
        }
        new AlertDialog.Builder(this).setTitle("Choose Vault credential").setItems(names, (d, i) ->
                new AlertDialog.Builder(this).setMessage("Bind "+names[i]+(
                " to this plugin? The secret stays encrypted in Vault and is " +
                "sent only to its configured HTTPS endpoint when an authentic" + "ated action runs."))
                .setPositiveButton("Bind", (x, y) -> {
            try {
                new PluginManager(this, store).bindCredential(id, names[i]);
                status.setText("Vault credential bound to plugin.");
            }
            catch (Exception e) {
                status.setText("Could not bind credential: "+e.getMessage());
            }
        })
                .setNegativeButton("Cancel", null).show()
                ).setNegativeButton("Cancel", null).show();
    }
    void vault() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        EditText n = field(b, "Credential name (e.g. github)", "");
        EditText v = field(b, "Secret / API token", "");
        v.setInputType(android.text.InputType.TYPE_CLASS_TEXT|
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        new AlertDialog.Builder(this).setTitle("Secure Vault").setView(b).setPositiveButton("Save",
                (d, w) -> {
            try {
                new VaultStore(this).put(n.getText().toString().trim(), v.getText().toString());
                status.setText("Credential encrypted and saved.");
            } catch (Exception e) {
                status.setText("Vault error: "+e.getMessage());
            }
        }).setNeutralButton("List saved names", (d, w) -> new AlertDialog.Builder(this).setTitle(
                "Vault entries").setItems(new VaultStore(this).names(), (x, y) -> new
                AlertDialog.Builder(this).setMessage("Delete credential "+new VaultStore(this).names
                ()[y]+"?").setPositiveButton("Delete", (z, k) -> new VaultStore(this).delete(new
                VaultStore(this).names()[y])).setNegativeButton("Cancel", null).show()).show())
                .setNegativeButton("Cancel", null).show();
    }
    void showMemory() {
        try {
            JSONArray a = new MemoryStore(store).list();
            String[] rows = new String[a.length()];
            for (int i = 0; i<a.length(); i++)rows[i] = a.getJSONObject(i).optString("fact");
            new AlertDialog.Builder(this).setTitle("Persistent memory").setItems(rows, (d, i) -> {
                final android.widget.EditText edit = new android.widget.EditText(this);
                edit.setText(rows[i]);
                new AlertDialog.Builder(this).setTitle("Edit memory").setView(edit)
                        .setPositiveButton("Save", (x, w) -> {
                    try {
                        new MemoryStore(store).update(a.getJSONObject(i).optString("id"),
                                edit.getText().toString());
                        showMemory();
                    } catch (Exception e) {
                        status.setText(e.getMessage());
                    }
                })
                        .setNeutralButton("Delete", (x, w) -> {
                    try {
                        new MemoryStore(store).forget(a.getJSONObject(i).optString("id"));
                        showMemory();
                    } catch (Exception e) {
                        status.setText(e.getMessage());
                    }
                })
                        .setNegativeButton("Cancel", null).show();
            })
                    .setNegativeButton(new MemoryStore(store).enabled() ? "Turn memory off":
                    "Turn memory on", (d, w) -> {
                MemoryStore m = new MemoryStore(store);
                m.setEnabled(!m.enabled());
                showMemory();
            }).setNeutralButton("Consolidate duplicates", (d, w) -> {
                try {
                    int removed = new MemoryStore(store).consolidate();
                    status.setText("Consolidated "+removed+" duplicate memory fact(s).");
                    showMemory();
                } catch (Exception e) {
                    status.setText(e.getMessage());
                }
            }).setPositiveButton("Close", null).show();
        } catch (Exception e) {
            status.setText(e.getMessage());
        }
    }
}

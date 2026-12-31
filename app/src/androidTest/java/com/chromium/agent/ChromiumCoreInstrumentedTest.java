package com.chromium.agent;
import android.content.Context;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import java.io.ByteArrayInputStream;
import java.io.File;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
@RunWith(AndroidJUnit4.class)
        public class ChromiumCoreInstrumentedTest {
    @Test public void vaultRoundTripsEncryptedCredential() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        VaultStore vault = new VaultStore(context);
        String key = "chromium_instrumented_smoke";
        try {
            vault.put(key, "temporary-test-secret");
            assertEquals("temporary-test-secret", vault.get(key));
            String encrypted = context.getSharedPreferences("chromium_vault", 0).getString(key, "");
            assertFalse("Vault preferences must not contain the plaintext secret.",
                    encrypted.contains("temporary-test-secret"));
        }  finally {
            vault.delete(key);
        }
    }
    @Test public void libraryStoresFilesAndNestedFolderMetadata() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        LibraryStore library = new LibraryStore(new Store(context));
        String suffix = String.valueOf(System.currentTimeMillis());
        String name = "chromium-smoke-"+suffix+".txt";
        String folder = "Smoke-"+suffix+"/Nested";
        try {
            library.createFolder(folder);
            library.importFile(name, new ByteArrayInputStream("Chromium library smoke test".getBytes
                    ("UTF-8")), "text/plain");
            library.moveToFolder(name, folder);
            assertEquals(1, library.listInFolder(folder).length);
            assertTrue(library.readText(name).contains("Chromium library smoke test"));
        }  finally {
            library.delete(name);
        }
    }
    @Test public void scheduledTasksCanBeQueuedAndCancelled() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        TaskQueue queue = new TaskQueue(context, new Store(context));
        org.json.JSONObject task = queue.enqueue("Smoke task",
                "Do not execute this smoke test task.", System.currentTimeMillis()+3600000L, "once");
        String id = task.getString("id");
        assertTrue(queue.remove(id));
        org.json.JSONArray remaining = queue.list();
        for (int i = 0; i<remaining.length(); i++)assertNotEquals(id, remaining.getJSONObject(i)
                .optString("id"));
    }
    @Test public void bundledOfflineVoiceProducesPlayableWav() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        OfflineVoice voice = new OfflineVoice(context);
        File wav = null;
        try {
            wav = voice.synthesize("Hello Sir.");
            assertNotNull(wav);
            assertTrue(wav.length()>44);
        }  finally {
            if (wav != null)wav.delete();
            voice.release();
        }
    }
    @Test public void queueRejectsInvalidTaskDefinitions() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        TaskQueue queue = new TaskQueue(context, new Store(context), false);
        try {
            queue.enqueue("", "A prompt", System.currentTimeMillis()+3600000L, "once");
            fail("Empty task title should be rejected.");
        }  catch (Exception expected) {
            assertTrue(expected.getMessage().contains("title"));
        }
        try {
            queue.enqueue("Valid title", "A prompt", System.currentTimeMillis()+3600000L, "hourly");
            fail("Unsupported cadence should be rejected.");
        }  catch (Exception expected) {
            assertTrue(expected.getMessage().contains("Cadence"));
        }
    }
    @Test public void scheduledTasksUsePersistentWorkManagerRequests() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        TaskQueue queue = new TaskQueue(context, new Store(context), false);
        org.json.JSONObject task = queue.enqueue("WorkManager smoke",
                "Do not execute this scheduled smoke task.", System.currentTimeMillis()+3600000L,
                "once");
        String id = task.getString("id");
        try {
            java.util.List<androidx.work.WorkInfo> work = androidx.work.WorkManager.getInstance(
                    context)
                    .getWorkInfosForUniqueWork("chromium_task_"+id).get(10,
                    java.util.concurrent.TimeUnit.SECONDS);
            assertFalse("A persistent worker request should be registered.", work.isEmpty());
            assertEquals(androidx.work.WorkInfo.State.ENQUEUED, work.get(0).getState());
        }  finally {
            assertTrue(queue.remove(id));
        }
    }
    @Test public void memoryFactsPersistAndDeduplicateWithoutSecrets() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        MemoryStore memory = new MemoryStore(new Store(context));
        String fact = "chromium memory smoke "+java.util.UUID.randomUUID();
        String id = null;
        try {
            memory.remember(fact, "instrumented-test");
            memory.remember(fact.toUpperCase(java.util.Locale.US)+"!", "instrumented-test");
            org.json.JSONArray all = memory.list();
            int count = 0;
            for (int i = 0; i<all.length(); i++)if (all.getJSONObject(i).optString("fact").equals(
                    fact)) {
                count++;
                id = all.getJSONObject(i).optString("id");
            }
            assertEquals(1, count);
            try {
                memory.remember("api_key: gsk_123456789012345678901234567890", "instrumented-test");
                fail("Secret-like memory must be rejected.");
            }  catch (Exception expected) {
                assertTrue(expected.getMessage().contains("Secrets"));
            }
        }  finally {
            if (id != null)memory.forget(id);
        }
    }
    @Test public void failedLibraryReplacementPreservesOriginalFile() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        LibraryStore library = new LibraryStore(new Store(context));
        String name = "chromium-transaction-"+System.currentTimeMillis()+".txt";
        try {
            library.importFile(name, new ByteArrayInputStream("original-content".getBytes("UTF-8")),
                    "text/plain");
            java.io.InputStream broken = new java.io.InputStream() {
                boolean first = true;
                @Override public int read() throws java.io.IOException {
                    if (first) {
                        first = false;
                        return 'x';
                    }
                    throw new java.io.IOException("simulated import failure");
                }
            };
            try {
                library.importFile(name, broken, "text/plain");
                fail("The simulated import should fail.");
            }  catch (java.io.IOException expected) {
                assertTrue(expected.getMessage().contains("simulated"));
            }
            assertEquals("original-content", library.readText(name));
            assertFalse(new File(context.getFilesDir(), "chromium/library/"+name+".part").exists());
        }  finally {
            library.delete(name);
        }
    }
    @Test public void queuedTasksCanBePausedAndResumed() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        TaskQueue queue = new TaskQueue(context, new Store(context), false);
        org.json.JSONObject task = queue.enqueue("Pause resume smoke", "Do not execute this task.",
                System.currentTimeMillis()+3600000L, "once");
        String id = task.getString("id");
        try {
            assertTrue(queue.pause(id));
            assertEquals("paused", new org.json.JSONObject(Store.read(new Store(context).safe(new
                    Store(context).tasks, id+".json"))).optString("state"));
            assertTrue(queue.resume(id));
            assertEquals("queued", new org.json.JSONObject(Store.read(new Store(context).safe(new
                    Store(context).tasks, id+".json"))).optString("state"));
        }  finally {
            queue.remove(id);
        }
    }
    @Test public void installedAdapterToolsRespectEnableState() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Store store = new Store(context);
        PluginManager manager = new PluginManager(context, store);
        File file = store.safe(store.plugins, "chromium_smoke_adapter.json");
        try {
            org.json.JSONObject action = new org.json.JSONObject()
                    .put("name", "list_items").put("description", "List smoke items")
                    .put("method", "GET").put("url", "https://api.example.com/items")
                    .put("parameters", new org.json.JSONObject().put("type", "object").put(
                    "properties", new org.json.JSONObject()));
            org.json.JSONObject manifest = new org.json.JSONObject().put("id",
                    "chromium_smoke_adapter")
                    .put("name", "Chromium smoke adapter").put("enabled", true).put("actions", new
                    org.json.JSONArray().put(action));
            Store.write(file, manifest.toString(), false);
            org.json.JSONArray definitions = new org.json.JSONArray();
            manager.addToolDefinitions(definitions);
            boolean found = false;
            for (int i = 0; i<definitions.length(); i++)if (
                    "adapter_chromium_smoke_adapter_list_items".equals(definitions.getJSONObject(i)
                    .getJSONObject("function").optString("name")))found = true;
            assertTrue("Enabled adapter action should be exposed as a model tool.", found);
            manager.setEnabled("chromium_smoke_adapter", false);
            definitions = new org.json.JSONArray();
            manager.addToolDefinitions(definitions);
            found = false;
            for (int i = 0; i<definitions.length(); i++)if (
                    "adapter_chromium_smoke_adapter_list_items".equals(definitions.getJSONObject(i)
                    .getJSONObject("function").optString("name")))found = true;
            assertFalse("Disabled adapter action must not be exposed.", found);
            assertEquals("confirm", manager.permissionForAction(
                    "adapter_chromium_smoke_adapter_list_items"));
            manager.setActionPermission("chromium_smoke_adapter", "list_items", "read");
            assertEquals("read", manager.permissionForAction(
                    "adapter_chromium_smoke_adapter_list_items"));
            manager.setActionPermission("chromium_smoke_adapter", "list_items", "deny");
            assertEquals("deny", manager.permissionForAction(
                    "adapter_chromium_smoke_adapter_list_items"));
            try {
                manager.install("http://127.0.0.1/manifest.json");
                fail("Insecure adapter manifests must be rejected.");
            }  catch (Exception expected) {
                assertTrue(expected.getMessage().contains("HTTPS"));
            }
        }  finally {
            file.delete();
        }
    }
    @Test public void digitalPdfTextIsExtractedAndIndexed() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File source = File.createTempFile("chromium-digital-pdf-", ".pdf", context.getCacheDir());
        String name = "chromium-digital-pdf-"+System.currentTimeMillis()+".pdf";
        LibraryStore library = new LibraryStore(new Store(context));
        try {
            try(PDDocument document = new PDDocument()) {
                PDPage page = new PDPage();
                document.addPage(page);
                try(com.tom_roush.pdfbox.pdmodel.PDPageContentStream stream =
                        new com.tom_roush.pdfbox.pdmodel.PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(com.tom_roush.pdfbox.pdmodel.font.PDType1Font.HELVETICA, 12);
                    stream.newLineAtOffset(72, 700);
                    stream.showText("Chromium selectable PDF text smoke");
                    stream.endText();
                }
                document.save(source);
            }
            String extracted = PdfEditor.extractText(context, source, 10);
            assertTrue(extracted.contains("Chromium selectable PDF text smoke"));
            try(java.io.FileInputStream input = new java.io.FileInputStream(source)) {
                library.importFile(name, input, "application/pdf");
            }
            assertTrue(library.readText(name).contains("Chromium selectable PDF text smoke"));
            assertTrue(OcrProcessor.extract(context, source).contains(
                    "Chromium selectable PDF text smoke"));
        }  finally {
            source.delete();
            library.delete(name);
            new Store(context).safe(new Store(context).indexes, source.getName()+".ocr.txt").delete();
        }
    }
    @Test public void mcpToolsRequireExplicitPermissionAndRespectReadOnlyHints() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Store store = new Store(context);
        PluginManager manager = new PluginManager(context, store);
        String id = "mcp_chromium_test_1234";
        File file = store.safe(store.plugins, id+".json");
        try {
            org.json.JSONObject readTool = new org.json.JSONObject().put("name", "read_items")
                    .put("description", "Read test items")
                    .put("inputSchema", new org.json.JSONObject().put("type", "object").put(
                    "properties", new org.json.JSONObject()))
                    .put("annotations", new org.json.JSONObject().put("readOnlyHint", true).put(
                    "destructiveHint", false));
            org.json.JSONObject writeTool = new org.json.JSONObject().put("name", "write_item")
                    .put("description", "Write test item")
                    .put("inputSchema", new org.json.JSONObject().put("type", "object").put(
                    "properties", new org.json.JSONObject()))
                    .put("annotations", new org.json.JSONObject().put("readOnlyHint", false).put(
                    "destructiveHint", true));
            org.json.JSONObject manifest = new org.json.JSONObject().put("kind", "mcp").put("id", id)
                    .put("name", "MCP test server").put("enabled", true)
                    .put("tools", new org.json.JSONArray().put(readTool).put(writeTool));
            Store.write(file, manifest.toString(), false);
            org.json.JSONArray definitions = new org.json.JSONArray();
            manager.addToolDefinitions(definitions);
            String readFunction = null, writeFunction = null;
            for (int i = 0; i<definitions.length(); i++) {
                String name = definitions.getJSONObject(i).getJSONObject("function").optString(
                        "name");
                if (name.contains("read_items"))readFunction = name;
                if (name.contains("write_item"))writeFunction = name;
            }
            assertNotNull(readFunction);
            assertNotNull(writeFunction);
            assertTrue(readFunction.length() <= 64);
            assertTrue(writeFunction.length() <= 64);
            assertEquals("confirm", manager.permissionForTool(readFunction));
            assertEquals("confirm", manager.permissionForTool(writeFunction));
            manager.setToolPermission(id, "read_items", "read");
            assertEquals("read", manager.permissionForTool(readFunction));
            manager.setToolPermission(id, "read_items", "deny");
            assertEquals("deny", manager.permissionForTool(readFunction));
            try {
                manager.setToolPermission(id, "write_item", "read");
                fail("Mutating MCP tools cannot be granted background read permission.");
            }  catch (Exception expected) {
                assertTrue(expected.getMessage().contains("read-only"));
            }
            manager.setToolPermission(id, "write_item", "allow");
            assertEquals("allow", manager.permissionForTool(writeFunction));
        }  finally {
            file.delete();
        }
    }
    @Test public void pdfRotationPreservesPageAndWritesNewCopy() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        File source = File.createTempFile("chromium-pdf-source-", ".pdf", context.getCacheDir());
        File rotated = null;
        try {
            try(PDDocument document = new PDDocument()) {
                document.addPage(new PDPage());
                document.save(source);
            }
            rotated = PdfEditor.rotate(context, source, -1, 90);
            try(PDDocument document = PDDocument.load(rotated)) {
                assertEquals(1, document.getNumberOfPages());
                assertEquals(90, document.getPage(0).getRotation());
            }
        }  finally {
            source.delete();
            if (rotated != null)rotated.delete();
        }
    }
    @Test public void mcpToolsAreExposedWithExplicitPermissionControls() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Store store = new Store(context);
        PluginManager manager = new PluginManager(context, store);
        String id = "mcp_chromium_test_12345678";
        File file = store.safe(store.plugins, id+".json");
        try {
            org.json.JSONObject tool = new org.json.JSONObject()
                    .put("name", "list_records")
                    .put("description", "List records from the test server")
                    .put("inputSchema", new org.json.JSONObject().put("type", "object")
                    .put("properties", new org.json.JSONObject()))
                    .put("annotations", new org.json.JSONObject().put("readOnlyHint", true));
            org.json.JSONObject manifest = new org.json.JSONObject().put("kind", "mcp")
                    .put("id", id).put("name", "Chromium test MCP").put("enabled", true)
                    .put("tools", new org.json.JSONArray().put(tool))
                    .put("permissions", new org.json.JSONObject());
            Store.write(file, manifest.toString(), false);
            org.json.JSONArray definitions = new org.json.JSONArray();
            manager.addToolDefinitions(definitions);
            String functionName = null;
            for (int i = 0; i<definitions.length(); i++) {
                org.json.JSONObject fn = definitions.getJSONObject(i).getJSONObject("function");
                if (fn.optString("name").startsWith("mcp_"+id+"_"))functionName = fn.optString(
                        "name");
            }
            assertNotNull("Cached MCP tool should be exposed to Groq.", functionName);
            assertTrue("Generated model tool names must fit the API limit.", functionName.length()
                    <= 64);
            assertEquals("confirm", manager.permissionForTool(functionName));
            manager.setToolPermission(id, "list_records", "read");
            assertEquals("read", manager.permissionForTool(functionName));
            manager.setToolPermission(id, "list_records", "deny");
            assertEquals("deny", manager.permissionForTool(functionName));
            manager.setToolPermission(id, "list_records", "allow");
            assertEquals("allow", manager.permissionForTool(functionName));
            manager.setToolPermission(id, "list_records", "read");
            assertEquals("read", manager.permissionForTool(functionName));
        }  finally {
            file.delete();
        }
    }
    @Test public void mcpCredentialHeadersCannotOverrideTransportHeaders() {
        assertTrue(McpClient.isSafeCredentialHeader("X-API-Key"));
        assertTrue(McpClient.isSafeCredentialHeader("Authorization"));
        assertFalse(McpClient.isSafeCredentialHeader("Mcp-Method"));
        assertFalse(McpClient.isSafeCredentialHeader("MCP-Protocol-Version"));
        assertFalse(McpClient.isSafeCredentialHeader("Content-Type"));
    }
    @Test public void mcpCatalogueRejectsTooShortQueriesBeforeNetworkAccess() throws Exception {
        try {
            McpClient.discover("ab");
            fail(("MCP catalogue queries shorter than three characters must be " + "rejected."));
        }  catch (Exception expected) {
            assertTrue(expected.getMessage().contains("three characters"));
        }
    }
    @Test public void remoteJsonSchemasAreNormalizedForGroqFunctionTools() throws Exception {
        org.json.JSONObject properties = new org.json.JSONObject()
                .put("filter", new org.json.JSONObject().put("oneOf", new org.json.JSONArray()
                .put(new org.json.JSONObject().put("type", "string"))
                .put(new org.json.JSONObject().put("type", "number"))))
                .put("items", new org.json.JSONObject().put("type", "array")
                .put("items", new org.json.JSONObject().put("type", "object")
                .put("properties", new org.json.JSONObject().put("id", new org.json.JSONObject().put
                ("type", "integer")))
                .put("required", new org.json.JSONArray().put("id").put("missing"))));
        org.json.JSONObject source = new org.json.JSONObject().put("type", "object")
                .put("properties", properties).put("required", new org.json.JSONArray().put("filter")
                .put("unknown"))
                .put("additionalProperties", true);
        org.json.JSONObject normalized = McpClient.modelSchema(source);
        assertEquals("object", normalized.optString("type"));
        assertFalse(normalized.optBoolean("additionalProperties", true));
        assertEquals(1, normalized.optJSONArray("required").length());
        org.json.JSONObject normalizedProperties = normalized.getJSONObject("properties");
        assertEquals("string", normalizedProperties.getJSONObject("filter").optString("type"));
        org.json.JSONObject nested = normalizedProperties.getJSONObject("items").getJSONObject(
                "items");
        assertEquals("object", nested.optString("type"));
        assertFalse(nested.optBoolean("additionalProperties", true));
        assertEquals(1, nested.optJSONArray("required").length());
        assertFalse(normalizedProperties.getJSONObject("filter").has("oneOf"));
    }
    @Test public void mcpParameterHeadersRouteNestedValuesAndEncodeUnsafeText() throws Exception {
        org.json.JSONObject nestedProperties = new org.json.JSONObject()
                .put("account", new org.json.JSONObject().put("type", "integer").put("x-mcp-header",
                "Account"));
        org.json.JSONObject schema = new org.json.JSONObject().put("type", "object").put(
                "properties",
                new org.json.JSONObject()
                .put("tenant", new org.json.JSONObject().put("type", "string").put("x-mcp-header",
                "Tenant"))
                .put("enabled", new org.json.JSONObject().put("type", "boolean").put("x-mcp-header",
                "Enabled"))
                .put("nested", new org.json.JSONObject().put("type", "object").put("properties",
                nestedProperties)));
        org.json.JSONObject args = new org.json.JSONObject().put("tenant", "eu-west").put("enabled",
                true)
                .put("nested", new org.json.JSONObject().put("account", 42));
        java.util.Map<String, String> headers = McpClient.parameterHeaders(schema, args);
        assertEquals("eu-west", headers.get("Mcp-Param-Tenant"));
        assertEquals("true", headers.get("Mcp-Param-Enabled"));
        assertEquals("42", headers.get("Mcp-Param-Account"));
        String encoded = McpClient.encodeParameterHeaderValue(" hello \u4e16\u754c ", "string");
        assertTrue(encoded.startsWith("=?base64?") && encoded.endsWith("?="));
        String payload = encoded.substring("=?base64?".length(), encoded.length()-2);
        assertEquals(" hello \u4e16\u754c ", new String(android.util.Base64.decode(payload,
                android.util.Base64.DEFAULT), "UTF-8"));
        try {
            McpClient.encodeParameterHeaderValue(9007199254740992L, "integer");
            fail("Unsafe integers must be rejected.");
        }
        catch (Exception expected) {
            assertTrue(expected.getMessage().contains("safe JavaScript integers"));
        }
    }
    @Test public void advertisedPersistentMemoryToolsExecute() throws Exception {
        android.content.Context context =
                androidx.test.core.app.ApplicationProvider.getApplicationContext();
        Store store = new Store(context);
        MemoryStore memory = new MemoryStore(store);
        String fact = "Chromium memory dispatch test "+java.util.UUID.randomUUID();
        memory.remember(fact, "test");
        try {
            Tools tools = new Tools(store, what -> true);
            String listed = tools.run("memory_list", "{}");
            assertTrue(listed.contains(fact));
            org.json.JSONArray facts = memory.list();
            String id = null;
            for (int i = 0; i<facts.length(); i++)if (fact.equals(facts.getJSONObject(i).optString(
                    "fact")))id = facts.getJSONObject(i).optString("id");
            assertNotNull(id);
            assertTrue(tools.run("memory_forget", new org.json.JSONObject().put("id", id).toString())
                    .contains("Removed"));
            assertFalse(tools.run("memory_list", "{}").contains(fact));
            assertTrue(tools.run("memory_consolidate", "{}").contains("duplicate memory fact"));
        } finally {
            org.json.JSONArray facts = memory.list();
            for (int i = 0; i<facts.length(); i++)if (fact.equals(facts.getJSONObject(i).optString(
                    "fact")))memory.forget(facts.getJSONObject(i).optString("id"));
        }
    }
    @Test public void invalidMcpHeaderAnnotationsAreExcludedFromToolLists() throws Exception {
        org.json.JSONObject validSchema = new org.json.JSONObject().put("type", "object")
                .put("properties", new org.json.JSONObject().put("region",
                new org.json.JSONObject().put("type", "string").put("x-mcp-header", "Region")));
        org.json.JSONObject valid = new org.json.JSONObject().put("name", "query").put("inputSchema",
                validSchema);
        assertTrue(McpClient.isValidToolDefinition(valid));
        assertTrue(McpClient.isValidToolDefinition(new org.json.JSONObject().put("name",
                "no_arguments")
                .put("inputSchema", new org.json.JSONObject().put("type", "object"))));
        org.json.JSONObject numeric = new org.json.JSONObject().put("name", "bad_number").put(
                "inputSchema",
                new org.json.JSONObject().put("type", "object").put("properties", new
                org.json.JSONObject().put("region",
                new org.json.JSONObject().put("type", "number").put("x-mcp-header", "Region"))));
        assertFalse(McpClient.isValidToolDefinition(numeric));
        org.json.JSONObject duplicate = new org.json.JSONObject().put("name", "bad_duplicate").put(
                "inputSchema",
                new org.json.JSONObject().put("type", "object").put("properties", new
                org.json.JSONObject()
                .put("region", new org.json.JSONObject().put("type", "string").put("x-mcp-header",
                "Region"))
                .put("nested", new org.json.JSONObject().put("type", "object").put("properties", new
                org.json.JSONObject()
                .put("tenant", new org.json.JSONObject().put("type", "string").put("x-mcp-header",
                "region"))))));
        assertFalse(McpClient.isValidToolDefinition(duplicate));
        org.json.JSONObject invalidName = new org.json.JSONObject().put("name", "bad_header").put(
                "inputSchema",
                new org.json.JSONObject().put("type", "object").put("properties", new
                org.json.JSONObject().put("region",
                new org.json.JSONObject().put("type", "string").put("x-mcp-header", "bad header"))));
        assertFalse(McpClient.isValidToolDefinition(invalidName));
    }
    @Test public void savedChatsCanBeDeletedWithoutTouchingOtherStorage() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Store store = new Store(context);
        String id = "delete-smoke-" + java.util.UUID.randomUUID();
        File saved = store.safe(store.chats, id + ".json");
        try {
            store.saveChat(id, new org.json.JSONObject().put("title", "Delete smoke")
                    .put("messages", new org.json.JSONArray()));
            assertTrue(saved.isFile());
            assertTrue(store.deleteChat(saved));
            assertFalse(saved.exists());
            try {
                store.deleteChat(new File(store.files, "unrelated.txt"));
                fail("A workspace file must never be accepted as a chat.");
            } catch (SecurityException expected) {
                assertTrue(expected.getMessage().contains("Invalid"));
            }
        } finally {
            saved.delete();
        }
    }
    @Test public void currentDateAndTimeToolsReturnDeviceLocalValues() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        Tools tools = new Tools(new Store(context), what -> false);
        assertTrue(tools.run("get_current_date", "{}").length() > 5);
        assertTrue(tools.run("get_current_time", "{}").contains("UTC"));
        String combined = tools.run("get_current_datetime", "{}");
        assertTrue(combined.contains("timezone"));
        assertTrue(combined.contains("iso_8601_local"));
    }
    @Test public void backgroundTaskNotificationsUseDistinctIds() {
        int first = TaskWorker.notificationIdFor("task-one");
        int second = TaskWorker.notificationIdFor("task-two");
        assertNotEquals(first, second);
        assertTrue(first > 0);
        assertTrue(second > 0);
    }

}

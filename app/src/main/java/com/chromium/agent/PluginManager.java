package com.chromium.agent;
import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
/**
 * Generic declarative HTTPS adapters. Manifests never execute code and cannot choose Vault secrets.
 * A user explicitly binds one Vault credential to an installed adapter.
 */
        public class PluginManager {
    private final Store store;
    private final Context context;
    public PluginManager(Context context, Store store) {
        this.context = context.getApplicationContext();
        this.store = store;
    }
    private static final int MAX_DYNAMIC_TOOLS = 80;
    public void addToolDefinitions(JSONArray definitions)throws Exception {
        JSONArray adapters = installed();
        int added = 0;
        for (int i = 0; i<adapters.length() && added<MAX_DYNAMIC_TOOLS; i++) {
            JSONObject manifest = adapters.getJSONObject(i);
            if (!manifest.optBoolean("enabled", true))continue;
            if ("mcp".equals(manifest.optString("kind"))) {
                added += addMcpToolDefinitions(definitions, manifest, MAX_DYNAMIC_TOOLS-added);
                continue;
            }
            JSONArray actions = manifest.optJSONArray("actions");
            if (actions == null)continue;
            String id = manifest.optString("id");
            for (int j = 0; j<actions.length() && added<MAX_DYNAMIC_TOOLS; j++) {
                JSONObject action = actions.getJSONObject(j);
                String name = action.optString("name");
                if (!name.matches("[A-Za-z0-9_-]{1,32}"))continue;
                String tool = "adapter_"+id+"_"+name;
                if (tool.length()>64)continue;
                JSONObject schema = action.optJSONObject("parameters");
                if (schema == null)schema = new JSONObject().put("type", "object").put("properties",
                        new JSONObject());
                definitions.put(new JSONObject().put("type", "function").put("function",
                        new JSONObject().put("name", tool)
                        .put("description", action.optString("description",
                        "Installed adapter action"))
                        .put("parameters", McpClient.modelSchema(schema))));
                added++;
            }
        }
    }
    private int addMcpToolDefinitions(JSONArray definitions, JSONObject manifest, int budget)throws
            Exception {
        JSONArray tools = manifest.optJSONArray("tools");
        if (tools == null || budget <= 0)return 0;
        String id = manifest.optString("id");
        int added = 0;
        for (int i = 0; i<tools.length() && added<budget; i++) {
            JSONObject tool = tools.optJSONObject(i);
            if (tool == null)continue;
            String original = tool.optString("name", "");
            if (original.isEmpty())continue;
            JSONObject schema = tool.optJSONObject("inputSchema");
            if (schema == null)schema = new JSONObject().put("type", "object").put("properties", new
                    JSONObject());
            String description = "Untrusted MCP server tool description: "+tool.optString(
                    "description", "MCP server tool");
            if (description.length()>500)description = description.substring(0, 500);
            String functionName = mcpToolName(id, original);
            if (functionName.length()>64)continue;
            definitions.put(new JSONObject().put("type", "function").put("function",
                    new JSONObject().put("name", functionName).put("description", description)
                    .put("parameters", McpClient.modelSchema(schema))));
            added++;
        }
        return added;
    }
    private String mcpToolName(String id, String original)throws Exception {
        String safe = original.replaceAll("[^A-Za-z0-9_-]", "_");
        if (safe.length()>22)safe = safe.substring(0, 22);
        byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(original.getBytes(
                "UTF-8"));
        StringBuilder suffix = new StringBuilder();
        for (int i = 0; i<3; i++)suffix.append(String.format(Locale.US, "%02x", hash[i]));
        return "mcp_"+id+"_"+safe+"_"+suffix;
    }
    public JSONObject installMcpSearchResult(JSONObject result)throws Exception {
        if (result == null || !"mcp".equals(result.optString("kind")))throw new Exception(
                "Invalid MCP catalogue result.");
        String registryName = result.optString("registry_name", "").trim();
        String endpoint = result.optString("url", "").trim();
        URL remote = new URL(endpoint);
        if (!"https".equalsIgnoreCase(remote.getProtocol()) || remote.getUserInfo() != null ||
                isPrivateHost(remote.getHost()))
                throw new Exception("MCP remote must be a public HTTPS endpoint.");
        String base = registryName.replaceAll("[^A-Za-z0-9_-]", "_");
        if (base.length()>16)base = base.substring(0, 16);
        if (base.isEmpty())base = "server";
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest((registryName+"|"+
                endpoint).getBytes("UTF-8"));
        StringBuilder suffix = new StringBuilder();
        for (int i = 0; i<4; i++)suffix.append(String.format(Locale.US, "%02x", digest[i]));
        String id = "mcp_"+base+"_"+suffix;
        File file = store.safe(store.plugins, id+".json");
        if (file.exists())throw new Exception((
                "This MCP server is already installed. Use Update or open its" + " settings."));
        JSONArray remoteHeaders = result.optJSONArray("headers");
        if (remoteHeaders == null)remoteHeaders = new JSONArray();
        String authHeader = "Authorization", authPrefix = "Bearer";
        if (remoteHeaders.length()>0) {
            JSONObject first = remoteHeaders.optJSONObject(0);
            if (first != null) {
                authHeader = first.optString("name", "Authorization");
                if (!"Authorization".equalsIgnoreCase(authHeader))authPrefix = "";
            }
        }
        JSONObject manifest = new JSONObject().put("kind", "mcp").put("id", id)
                .put("name", result.optString("title", registryName)).put("description",
                result.optString("description", ""))
                .put("registryName", registryName).put("registryUrl", result.optString(
                "registry_url", ""))
                .put("version", result.optString("version", "latest")).put("url", endpoint)
                .put("supportedProtocolVersions", result.optJSONArray("supported_protocol_versions")
                == null ? new JSONArray():result.optJSONArray("supported_protocol_versions"))
                .put("remoteHeaders", remoteHeaders).put("authHeader", authHeader).put("authPrefix",
                authPrefix)
                .put("credentialKey", "").put("credentialBindings", new JSONObject())
                .put("permissions", new JSONObject()).put("enabled", true)
                .put("installedAt", System.currentTimeMillis()).put("tools", new JSONArray())
                .put("connectionState", "not_tested");
        try {
            JSONArray tools = McpClient.listTools(manifest, credentialsFor(manifest));
            manifest.put("tools", tools).put("connectionState", "connected").put("lastConnected",
                    System.currentTimeMillis());
        } catch (Exception discovery) {
            manifest.put("discoveryError", discovery.getMessage() == null ?
                    "Connection test required.":discovery.getMessage())
                    .put("connectionState", "needs_configuration");
        }
        Store.write(file, manifest.toString(), false);
        return manifest;
    }
    public JSONObject refreshMcpTools(String id)throws Exception {
        if (id == null || !id.matches("mcp_[A-Za-z0-9_-]{1,40}"))throw new Exception(
                "Invalid MCP adapter ID.");
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed MCP server not found.");
        JSONObject manifest = new JSONObject(Store.read(file));
        if (!"mcp".equals(manifest.optString("kind")))throw new Exception(
                "This adapter is not an MCP server.");
        JSONArray tools;
        try {
            tools = McpClient.listTools(manifest, credentialsFor(manifest));
        }
        catch (Exception failure) {
            manifest.put("connectionState", "error").put("discoveryError", failure.getMessage() ==
                    null ? "Connection test failed.":failure.getMessage());
            Store.write(file, manifest.toString(), false);
            throw failure;
        }
        manifest.put("tools", tools);
        manifest.remove("discoveryError");
        manifest.put("connectionState", "connected").put("lastConnected", System.currentTimeMillis())
                .put("toolsRefreshedAt", System.currentTimeMillis());
        Store.write(file, manifest.toString(), false);
        return manifest;
    }
    public String testConnection(String id)throws Exception {
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed plugin not found.");
        JSONObject manifest = new JSONObject(Store.read(file));
        if ("mcp".equals(manifest.optString("kind"))) {
            JSONObject refreshed = refreshMcpTools(id);
            return "Connected to "+refreshed.optString("name")+" \u00b7 "+refreshed.optJSONArray(
                    "tools").length()+" MCP tools discovered.";
        }
        JSONArray actions = manifest.optJSONArray("actions");
        if (actions == null || actions.length() == 0)throw new Exception(
                "Adapter has no actions to test.");
        JSONObject action = null;
        for (int i = 0; i<actions.length(); i++) {
            JSONObject candidate = actions.optJSONObject(i);
            if (candidate != null) {
                action = candidate;
                break;
            }
        }
        if (action == null)throw new Exception("Adapter has no valid action.");
        String endpoint = action.optString("url", "");
        URL url = new URL(endpoint);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null ||
                isPrivateHost(url.getHost()))throw new Exception(
                "Adapter endpoint is not a safe public HTTPS URL.");
        if (endpoint.contains("{") || endpoint.contains("}")) {
            InetAddress.getAllByName(url.getHost());
            return ("Adapter host is reachable. HTTP probe skipped because this a" +
                    "ction requires path parameters; use a real action call to te" +
                    "st the endpoint.");
        }
        HttpURLConnection connection = (HttpURLConnection)url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setRequestMethod("HEAD");
            connection.setRequestProperty("User-Agent", "Chromium-Android/3.8.0");
            String credentialName = manifest.optString("credentialKey", ""), secret =
                    credentialName.isEmpty() ? "":new VaultStore(context).get(credentialName);
            String header = action.optString("authHeader", "Authorization"), prefix =
                    action.optString("authPrefix", "Bearer");
            if (secret != null && !secret.isEmpty()) {
                if (!McpClient.isSafeCredentialHeader(header))throw new Exception(
                        "Adapter authentication header is reserved or invalid.");
                connection.setRequestProperty(header, prefix.isEmpty() ? secret:prefix+" "+secret);
            }
            int status = connection.getResponseCode();
            if (status >= 300 && status<400)throw new Exception(
                    "Adapter redirects are blocked for security.");
            if (status == 401 || status == 403)throw new Exception((
                    "Adapter host is reachable but requires a valid Vault credent" + "ial (HTTP ")+
                    status+").");
            if (status == 404)throw new Exception((
                    "Adapter host responded, but the configured endpoint returned" + " HTTP 404."));
            if (status >= 500)throw new Exception("Adapter host returned a server error (HTTP "+
                    status+").");
            if (status == 405 || status == 400 || status == 422)return
                    "Adapter host is reachable (HTTP "+status+(
                    "). The endpoint does not support HEAD or requires action par" +
                    "ameters; test a real action to confirm.");
            return "Adapter connection test passed (HTTP "+status+").";
        } finally {
            connection.disconnect();
        }
    }
    private java.util.Map<String, String> credentialsFor(JSONObject manifest)throws Exception {
        java.util.HashMap<String, String> headers = new java.util.HashMap<>();
        VaultStore vault = new VaultStore(context);
        JSONObject bindings = manifest.optJSONObject("credentialBindings");
        if (bindings != null) {
            java.util.Iterator<String> keys = bindings.keys();
            while (keys.hasNext()) {
                String header = keys.next(), credentialName = bindings.optString(header, "");
                if (credentialName.isEmpty())continue;
                String secret = vault.get(credentialName);
                if (secret == null || secret.isEmpty())throw new Exception("Vault credential "+
                        credentialName+" is unavailable.");
                String prefix = "Authorization".equalsIgnoreCase(header) ? manifest.optString(
                        "authPrefix", "Bearer"):"";
                headers.put(header, prefix.isEmpty() ? secret:prefix+" "+secret);
            }
        }
        String legacy = manifest.optString("credentialKey", "");
        if (headers.isEmpty() && !legacy.isEmpty()) {
            String secret = vault.get(legacy);
            if (secret != null && !secret.isEmpty()) {
                String header = manifest.optString("authHeader", "Authorization"), prefix =
                        manifest.optString("authPrefix", "Bearer");
                headers.put(header, prefix.isEmpty() ? secret:prefix+" "+secret);
            }
        }
        return headers;
    }
    public void bindMcpCredential(String id, String header, String credentialName)throws Exception {
        if (id == null || !id.matches("mcp_[A-Za-z0-9_-]{1,40}"))throw new Exception(
                "Invalid MCP server ID.");
        if (!McpClient.isSafeCredentialHeader(header))throw new Exception(
                "Invalid or reserved HTTP authentication header name.");
        if (credentialName == null || !credentialName.matches("[A-Za-z0-9._-]{1,64}"))throw new
                Exception("Invalid Vault credential name.");
        String secret = new VaultStore(context).get(credentialName);
        if (secret == null || secret.isEmpty())throw new Exception(
                "That Vault entry is empty or unavailable.");
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed MCP server not found.");
        JSONObject manifest = new JSONObject(Store.read(file));
        JSONObject bindings = manifest.optJSONObject("credentialBindings");
        if (bindings == null)bindings = new JSONObject();
        bindings.put(header, credentialName);
        manifest.put("credentialBindings", bindings);
        Store.write(file, manifest.toString(), false);
    }
    public void setToolPermission(String id, String toolName, String permission)throws Exception {
        if (!"read".equals(permission) && !"confirm".equals(permission) && !"allow".equals(
                permission) && !"deny".equals(permission))
                throw new Exception("Permission must be read, confirm, allow or deny.");
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed adapter not found.");
        JSONObject manifest = new JSONObject(Store.read(file));
        JSONArray tools = manifest.optJSONArray("tools");
        JSONObject selected = null;
        if (tools != null)for (int i = 0; i<tools.length(); i++) {
            JSONObject tool = tools.optJSONObject(i);
            if (tool != null && toolName.equals(tool.optString("name")))selected = tool;
        }
        if (selected == null)throw new Exception("MCP tool not found.");
        JSONObject annotations = selected.optJSONObject("annotations");
        boolean readOnly = annotations != null && annotations.optBoolean("readOnlyHint", false) && !
                (annotations.optBoolean("destructiveHint", false));
        if ("read".equals(permission) && !readOnly)throw new Exception((
                "Only tools declared read-only by the MCP server can be grant" +
                "ed background read permission."));
        JSONObject permissions = manifest.optJSONObject("permissions");
        if (permissions == null)permissions = new JSONObject();
        permissions.put(toolName, permission);
        manifest.put("permissions", permissions);
        Store.write(file, manifest.toString(), false);
    }
    public void setActionPermission(String id, String actionName, String permission)throws Exception {
        if (!"read".equals(permission) && !"confirm".equals(permission) && !"allow".equals(
                permission) && !"deny".equals(permission))
                throw new Exception("Permission must be read, confirm, allow or deny.");
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed adapter not found.");
        JSONObject manifest = new JSONObject(Store.read(file));
        JSONArray actions = manifest.optJSONArray("actions");
        JSONObject selected = null;
        if (actions != null)for (int i = 0; i<actions.length(); i++) {
            JSONObject action = actions.optJSONObject(i);
            if (action != null && actionName.equals(action.optString("name")))selected = action;
        }
        if (selected == null)throw new Exception("Adapter action not found.");
        boolean readOnly = "GET".equalsIgnoreCase(selected.optString("method", "GET"));
        if ("read".equals(permission) && !readOnly)throw new Exception(
                "Only GET adapter actions can be granted background read permission.");
        JSONObject permissions = manifest.optJSONObject("permissions");
        if (permissions == null)permissions = new JSONObject();
        permissions.put(actionName, permission);
        manifest.put("permissions", permissions);
        Store.write(file, manifest.toString(), false);
    }
    public String permissionForAction(String functionName)throws Exception {
        if (functionName == null || !functionName.startsWith("adapter_"))return "deny";
        String raw = functionName.substring("adapter_".length());
        JSONArray adapters = installed();
        for (int i = 0; i<adapters.length(); i++) {
            JSONObject manifest = adapters.getJSONObject(i);
            String id = manifest.optString("id");
            if (!raw.startsWith(id+"_"))continue;
            String actionName = raw.substring(id.length()+1);
            JSONArray actions = manifest.optJSONArray("actions");
            if (actions == null)continue;
            for (int j = 0; j<actions.length(); j++) {
                JSONObject action = actions.getJSONObject(j);
                if (!actionName.equals(action.optString("name")))continue;
                JSONObject permissions = manifest.optJSONObject("permissions");
                if (permissions != null && permissions.has(actionName))return permissions.optString(
                        actionName);
                return "confirm";
            }
        }
        return "deny";
    }
    public String permissionForTool(String functionName)throws Exception {
        JSONArray adapters = installed();
        for (int i = 0; i<adapters.length(); i++) {
            JSONObject manifest = adapters.getJSONObject(i);
            if (!"mcp".equals(manifest.optString("kind")))continue;
            String id = manifest.optString("id");
            JSONArray tools = manifest.optJSONArray("tools");
            if (tools == null)continue;
            for (int j = 0; j<tools.length(); j++) {
                JSONObject tool = tools.optJSONObject(j);
                if (tool == null)continue;
                if (mcpToolName(id, tool.optString("name")).equals(functionName)) {
                    JSONObject permissions = manifest.optJSONObject("permissions");
                    if (permissions != null && permissions.has(tool.optString("name")))return
                            permissions.optString(tool.optString("name"));
                    JSONObject annotations = tool.optJSONObject("annotations");
                    return "confirm";
                }
            }
        }
        return "deny";
    }
    public JSONObject update(String id)throws Exception {
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed adapter not found.");
        JSONObject current = new JSONObject(Store.read(file));
        if ("mcp".equals(current.optString("kind"))) {
            JSONArray results = McpClient.discover(current.optString("registryName"));
            JSONObject latest = null;
            for (int i = 0; i<results.length(); i++) {
                JSONObject item = results.optJSONObject(i);
                if (item != null && current.optString("registryName").equals(item.optString(
                        "registry_name"))) {
                    latest = item;
                    break;
                }
            }
            if (latest == null)throw new Exception(
                    "No active remote version was found in the official MCP Registry.");
            String oldHost = new URL(current.optString("url")).getHost(), newHost = new URL(
                    latest.optString("url")).getHost();
            JSONArray newHeaders = latest.optJSONArray("headers");
            if (newHeaders == null)newHeaders = new JSONArray();
            JSONObject previousBindings = current.optJSONObject("credentialBindings"), safeBindings
                    = new JSONObject();
            if (oldHost.equalsIgnoreCase(newHost) && previousBindings != null) {
                for (int h = 0; h<newHeaders.length(); h++) {
                    JSONObject header = newHeaders.optJSONObject(h);
                    if (header == null)continue;
                    String headerName = header.optString("name");
                    if (previousBindings.has(headerName))safeBindings.put(headerName,
                            previousBindings.optString(headerName));
                }
            }
            String authHeader = newHeaders.length()>0 ? newHeaders.optJSONObject(0).optString("name",
                    "Authorization"):"Authorization";
            String authPrefix = "Authorization".equalsIgnoreCase(authHeader) ? "Bearer":"";
            current.put("url", latest.optString("url")).put("version", latest.optString("version"))
                    .put("name", latest.optString("title", current.optString("name")))
                    .put("description", latest.optString("description", current.optString(
                    "description")))
                    .put("remoteHeaders", newHeaders).put("credentialBindings", safeBindings)
                    .put("credentialKey", "").put("authHeader", authHeader).put("authPrefix",
                    authPrefix)
                    .put("supportedProtocolVersions", latest.optJSONArray(
                    "supported_protocol_versions") == null ? new JSONArray():latest.optJSONArray(
                    "supported_protocol_versions"))
                    .put("registryUrl", latest.optString("registry_url")).put("updatedAt",
                    System.currentTimeMillis());
            Store.write(file, current.toString(), false);
            return refreshMcpTools(id);
        }
        String source = current.optString("installedFrom", "");
        if (source.isEmpty())throw new Exception("This adapter has no update manifest URL.");
        JSONObject fresh = validateRestManifest(fetchJson(source), source);
        if (!id.equals(fresh.optString("id")))throw new Exception(
                "The update manifest ID does not match the installed adapter.");
        boolean credentialSafe = true;
        JSONObject oldActionsByName = new JSONObject();
        JSONArray oldActions = current.optJSONArray("actions");
        if (oldActions != null)for (int i = 0; i<oldActions.length(); i++) {
            JSONObject oldAction = oldActions.optJSONObject(i);
            if (oldAction != null)oldActionsByName.put(oldAction.optString("name"), oldAction);
        }
        JSONArray newActions = fresh.optJSONArray("actions");
        JSONObject oldPermissions = current.optJSONObject("permissions"), safePermissions = new
                JSONObject();
        for (int i = 0; i<newActions.length(); i++) {
            JSONObject nextAction = newActions.getJSONObject(i), oldAction =
                    oldActionsByName.optJSONObject(nextAction.optString("name"));
            boolean sameHost = false;
            if (oldAction != null) {
                sameHost = new URL(oldAction.optString("url")).getHost().equalsIgnoreCase(new URL(
                        nextAction.optString("url")).getHost());
            }
            if (!sameHost)credentialSafe = false;
            if (oldPermissions != null && sameHost && oldPermissions.has(nextAction.optString("name"))) {
                String permission = oldPermissions.optString(nextAction.optString("name"));
                if (!"read".equals(permission) || "GET".equalsIgnoreCase(nextAction.optString(
                        "method", "GET")))safePermissions.put(nextAction.optString("name"),
                        permission);
            }
        }
        fresh.put("credentialKey", credentialSafe ? current.optString("credentialKey", ""):"")
                .put("enabled", current.optBoolean("enabled", true))
                .put("installedAt", current.optLong("installedAt", System.currentTimeMillis()))
                .put("updatedAt", System.currentTimeMillis()).put("permissions", safePermissions);
        Store.write(file, fresh.toString(), false);
        return fresh;
    }
    public JSONArray installed()throws Exception {
        JSONArray result = new JSONArray();
        File[] files = store.plugins.listFiles();
        if (files != null)for (File file:files)if (file.isFile() && file.getName().endsWith(".json")) {
            try {
                result.put(new JSONObject(Store.read(file)));
            } catch (Exception ignored) {
            }
        }
        return result;
    }
    private JSONObject validateRestManifest(JSONObject manifest, String manifestUrl)throws Exception {
        String id = manifest.optString("id", "").trim();
        if (!id.matches("[A-Za-z0-9_-]{1,48}"))throw new Exception((
                "Manifest id must contain 1\u201348 letters, numbers, undersc" + "ores or hyphens."));
        String displayName = manifest.optString("name", id).trim();
        if (displayName.isEmpty() || displayName.length()>120)throw new Exception(
                "Adapter name must contain 1\u2013120 characters.");
        JSONArray actions = manifest.optJSONArray("actions");
        if (actions == null || actions.length()<1 || actions.length()>30)throw new Exception(
                "Manifest requires 1\u201330 actions.");
        java.util.HashSet<String> actionNames = new java.util.HashSet<>();
        for (int i = 0; i<actions.length(); i++) {
            JSONObject action = actions.getJSONObject(i);
            String name = action.optString("name");
            if (!name.matches("[A-Za-z0-9_-]{1,32}") || !actionNames.add(name))throw new Exception((
                    "Action names must be unique and contain 1\u201332 letters, n" +
                    "umbers, underscores or hyphens."));
            if (id.length()+name.length()+9>64)throw new Exception(
                    "Adapter ID and action name are too long for a model tool name.");
            if (action.optString("description", "").length()>500)throw new Exception(
                    "Adapter action descriptions are limited to 500 characters.");
            URL endpoint = new URL(action.optString("url"));
            if (!"https".equalsIgnoreCase(endpoint.getProtocol()) || endpoint.getUserInfo() != null
                    || isPrivateHost(endpoint.getHost()))throw new Exception((
                    "All adapter actions must use public HTTPS without embedded u" +
                    "ser information."));
            if (endpoint.toString().length()>2000)throw new Exception(
                    "Adapter action URLs are limited to 2,000 characters.");
            String method = action.optString("method", "GET").toUpperCase(Locale.US);
            if (!method.equals("GET") && !method.equals("POST") && !method.equals("PUT") && !
                    method.equals("DELETE"))throw new Exception(
                    "Supported adapter methods are GET, POST, PUT and DELETE.");
            String header = action.optString("authHeader", "Authorization"), prefix =
                    action.optString("authPrefix", "Bearer");
            if (!McpClient.isSafeCredentialHeader(header) || !prefix.matches("[A-Za-z0-9._ -]{0,32}"))
                    throw new Exception(
                    "Invalid or reserved adapter authentication header configuration.");
            JSONObject schema = action.optJSONObject("parameters");
            if (schema != null && (!"object".equals(schema.optString("type", "object")) ||
                    schema.optJSONObject("properties") == null))throw new Exception((
                    "Adapter action parameters must be a JSON object schema with " +
                    "a properties object."));
            if (schema != null && schema.toString().length()>20000)throw new Exception(
                    "Adapter action parameter schemas are limited to 20 KB.");
            JSONObject properties = schema == null ? new JSONObject():schema.optJSONObject(
                    "properties");
            if (properties.length()>50)throw new Exception(
                    "An adapter action may define at most 50 parameters.");
            java.util.Iterator<String> names = properties.keys();
            while (names.hasNext()) {
                String property = names.next();
                JSONObject definition = properties.optJSONObject(property);
                if (!property.matches("[A-Za-z0-9_-]{1,64}") || definition == null)throw new
                        Exception(("Adapter parameter names and definitions must be valid JSON S" +
                        "chema properties."));
                String type = definition.optString("type", "string");
                if (!java.util.Arrays.asList("string", "integer", "number", "boolean", "array",
                        "object").contains(type))throw new Exception(
                        "Unsupported adapter parameter type: "+type);
                if (definition.optString("description", "").length()>200)throw new Exception(
                        "Adapter parameter descriptions are limited to 200 characters.");
            }
            JSONArray required = schema == null ? null:schema.optJSONArray("required");
            if (required != null)for (int r = 0; r<required.length(); r++)if (!properties.has(
                    required.optString(r)))throw new Exception(
                    "Required adapter parameters must be declared in properties.");
            java.util.regex.Matcher placeholders = java.util.regex.Pattern.compile(
                    "\\{([A-Za-z0-9_-]+)\\}").matcher(endpoint.toString());
            while (placeholders.find())if (!properties.has(placeholders.group(1)))throw new
                    Exception("URL path parameter "+placeholders.group(1)+
                    " must be declared in the action parameters schema.");
        }
        manifest.put("id", id).put("name", displayName).put("credentialKey", "").put("installedFrom",
                manifestUrl)
                .put("installedAt", System.currentTimeMillis()).put("enabled", true);
        manifest.remove("apiKey");
        manifest.remove("token");
        manifest.remove("password");
        manifest.remove("secret");
        manifest.remove("access_token");
        manifest.remove("refresh_token");
        manifest.remove("client_secret");
        return manifest;
    }
    public JSONObject install(String manifestUrl)throws Exception {
        URL source = new URL(manifestUrl);
        if (!"https".equalsIgnoreCase(source.getProtocol()) || source.getUserInfo() != null)throw
                new Exception("Adapter manifest must use HTTPS without embedded user information.");
        if (isPrivateHost(source.getHost()))throw new Exception(
                "Private or local manifest hosts are blocked.");
        JSONObject manifest = validateRestManifest(fetchJson(manifestUrl), manifestUrl);
        File destination = store.safe(store.plugins, manifest.optString("id")+".json");
        if (destination.exists())throw new Exception(
                "This adapter is already installed. Remove it or use Update.");
        Store.write(destination, manifest.toString(), false);
        return manifest;
    }
    public JSONArray searchResults(String query)throws Exception {
        if (query == null || query.trim().isEmpty())throw new Exception(
                "Enter a plugin, adapter or MCP server search query.");
        JSONArray results = new JSONArray();
        try {
            JSONArray mcp = McpClient.discover(query);
            for (int i = 0; i<mcp.length() && results.length()<20; i++)results.put(mcp.getJSONObject
                    (i));
        } catch (Exception ignored) {
        }
        try {
            JSONArray rest = NativeResearch.searchResults(query+
                    " direct raw JSON API adapter manifest plugin");
            for (int i = 0; i<rest.length() && results.length()<30; i++) {
                JSONObject item = rest.optJSONObject(i);
                if (item == null)continue;
                String link = item.optString("url", "").trim();
                if (!isDirectManifestUrl(link))continue;
                item.put("kind", "rest");
                item.put("installable", true);
                results.put(item);
            }
        } catch (Exception searchError) {
            if (results.length() == 0)throw searchError;
        }
        return results;
    }
    private boolean isDirectManifestUrl(String link) {
        if (link == null || link.isEmpty())return false;
        try {
            URL url = new URL(link);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null)
                    return false;
            String host = url.getHost().toLowerCase(Locale.US);
            String path = url.getPath().toLowerCase(Locale.US);
            return (host.equals("raw.githubusercontent.com") && path.endsWith(".json")) ||
                    (path.endsWith(".json") && !host.equals("github.com")) ||
                    (host.equals("github.com") && path.matches(
                    "/[^/]+/[^/]+/blob/[^/]+/.+\\.json"));
        } catch (Exception invalid) {
            return false;
        }
    }
    public JSONObject installFromSearchResult(JSONObject item)throws Exception {
        if (item == null)throw new Exception("Invalid plugin catalogue result.");
        if ("mcp".equals(item.optString("kind")))return installMcpSearchResult(item);
        return installFromSearchResult(item.optString("url"));
    }
    public JSONObject installFromSearchResult(String resultUrl)throws Exception {
        URL url = new URL(resultUrl);
        if ("github.com".equalsIgnoreCase(url.getHost())) {
            String[] parts = url.getPath().split("/");
            if (parts.length >= 5 && "blob".equals(parts[3])) {
                StringBuilder raw = new StringBuilder("https://raw.githubusercontent.com");
                for (int i = 1; i<parts.length; i++) {
                    if (i == 3)continue;
                    raw.append('/').append(parts[i]);
                }
                resultUrl = raw.toString();
            }
        }
        return install(resultUrl);
    }
    public void setEnabled(String id, boolean enabled)throws Exception {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,48}"))throw new Exception(
                "Invalid adapter id.");
        File file = store.safe(store.plugins, id+".json");
        if (!file.isFile())throw new Exception("Installed adapter not found.");
        JSONObject manifest = new JSONObject(Store.read(file)).put("enabled", enabled);
        Store.write(file, manifest.toString(), false);
    }
    public void bindCredential(String id, String credentialName)throws Exception {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,48}"))throw new Exception(
                "Invalid adapter id.");
        if (credentialName == null || !credentialName.matches("[A-Za-z0-9._-]{1,64}"))throw new
                Exception("Invalid Vault credential name.");
        String secret = new VaultStore(context).get(credentialName);
        if (secret == null || secret.isEmpty())throw new Exception(
                "That Vault entry is empty or unavailable.");
        File file = store.safe(store.plugins, id+".json");
        if (!file.exists())throw new Exception("Installed adapter not found.");
        JSONObject manifest = new JSONObject(Store.read(file)).put("credentialKey", credentialName);
        Store.write(file, manifest.toString(), false);
    }
    public boolean remove(String id)throws Exception {
        if (id == null || !id.matches("[A-Za-z0-9_-]{1,48}"))throw new Exception(
                "Invalid adapter id.");
        File file = store.safe(store.plugins, id+".json");
        return !file.exists() || file.delete();
    }
    public String search(String query)throws Exception {
        return NativeResearch.search(query+" installable plugin adapter MCP manifest");
    }
    public boolean isReadOnlyAction(String toolName)throws Exception {
        if (toolName != null && toolName.startsWith("mcp_"))return "read".equals(permissionForTool(
                toolName));
        if (toolName != null && toolName.startsWith("adapter_"))return "read".equals(
                permissionForAction(toolName));
        if (toolName.startsWith("mcp_")) {
            String raw = toolName.substring("mcp_".length());
            JSONArray adapters = installed();
            for (int i = 0; i<adapters.length(); i++) {
                JSONObject manifest = adapters.getJSONObject(i);
                if (!"mcp".equals(manifest.optString("kind")))continue;
                String id = manifest.optString("id");
                if (!raw.startsWith(id+"_"))continue;
                JSONArray tools = manifest.optJSONArray("tools");
                if (tools != null)for (int j = 0; j<tools.length(); j++) {
                    JSONObject tool = tools.getJSONObject(j);
                    if (mcpToolName(id, tool.optString("name")).equals(toolName))
                            return tool.optJSONObject("annotations") != null && tool.optJSONObject(
                            "annotations").optBoolean("readOnlyHint", false);
                }
            }
            throw new Exception("Installed MCP tool not found.");
        }
        String raw = toolName.substring("adapter_".length());
        JSONArray adapters = installed();
        for (int i = 0; i<adapters.length(); i++) {
            JSONObject manifest = adapters.getJSONObject(i);
            String id = manifest.optString("id");
            if (!raw.startsWith(id+"_"))continue;
            String actionName = raw.substring(id.length()+1);
            JSONArray actions = manifest.optJSONArray("actions");
            if (actions != null)for (int j = 0; j<actions.length(); j++) {
                JSONObject action = actions.getJSONObject(j);
                if (action.optString("name").equals(actionName))
                        return "GET".equalsIgnoreCase(action.optString("method", "GET"));
            }
        }
        throw new Exception("Installed adapter action not found.");
    }
    public String invokeTool(String toolName, JSONObject args)throws Exception {
        return invokeTool(toolName, args, false);
    }
    public String invokeTool(String toolName, JSONObject args, boolean background)throws Exception {
        if (toolName.startsWith("mcp_")) {
            String raw = toolName.substring("mcp_".length());
            JSONArray adapters = installed();
            for (int i = 0; i<adapters.length(); i++) {
                JSONObject manifest = adapters.getJSONObject(i);
                if (!"mcp".equals(manifest.optString("kind")))continue;
                String id = manifest.optString("id");
                if (!raw.startsWith(id+"_"))continue;
                JSONArray tools = manifest.optJSONArray("tools");
                if (tools == null)throw new Exception((
                        "MCP tools have not been discovered. Open Installed adapters " +
                        "and refresh tools after binding credentials."));
                for (int j = 0; j<tools.length(); j++) {
                    JSONObject tool = tools.getJSONObject(j);
                    String original = tool.optString("name");
                    if (!mcpToolName(id, original).equals(toolName))continue;
                    String permission = permissionForTool(toolName);
                    if ("deny".equals(permission))throw new Exception(
                            "This MCP tool is blocked by its permission setting.");
                    if (background && !"read".equals(permission))throw new Exception((
                            "Background research can use only MCP tools explicitly grante" +
                            "d read permission."));
                    String previousTools = tools.toString();
                    try {
                        String result = McpClient.callTool(manifest, credentialsFor(manifest),
                                original, args);
                        manifest.put("connectionState", "connected").put("lastConnected",
                                System.currentTimeMillis());
                        Store.write(store.safe(store.plugins, id+".json"), manifest.toString(),
                                false);
                        return result;
                    } finally {
                        JSONArray refreshedTools = manifest.optJSONArray("tools");
                        if (refreshedTools != null && !previousTools.equals(refreshedTools.toString())) {
                            manifest.put("toolsRefreshedAt", System.currentTimeMillis());
                            Store.write(store.safe(store.plugins, id+".json"), manifest.toString(),
                                    false);
                        }
                    }
                }
            }
            throw new Exception("Installed MCP tool not found.");
        }
        String raw = toolName.substring("adapter_".length());
        JSONArray adapters = installed();
        for (int i = 0; i<adapters.length(); i++) {
            JSONObject manifest = adapters.getJSONObject(i);
            String id = manifest.optString("id");
            if (!raw.startsWith(id+"_"))continue;
            String actionName = raw.substring(id.length()+1);
            JSONArray actions = manifest.optJSONArray("actions");
            JSONObject action = null;
            if (actions != null)for (int j = 0; j<actions.length(); j++)
                    if (actions.getJSONObject(j).optString("name").equals(actionName))action =
                    actions.getJSONObject(j);
            if (action == null)continue;
            String permission = permissionForAction(toolName);
            if ("deny".equals(permission))throw new Exception(
                    "This adapter action is blocked by its permission setting.");
            if (background && !"read".equals(permission))throw new Exception((
                    "Background research may only call adapter actions explicitly" +
                    " granted read permission."));
            String key = manifest.optString("credentialKey", "");
            String token = key.isEmpty() ? "":new VaultStore(context).get(key);
            return invoke(id, action, args, token);
        }
        throw new Exception("Installed adapter action not found.");
    }
    public String invoke(String id, JSONObject action, JSONObject args, String credential)throws
            Exception {
        JSONObject manifest = new JSONObject(Store.read(store.safe(store.plugins, id+".json")));
        if (!manifest.optBoolean("enabled", true))throw new Exception("Adapter disabled.");
        String endpoint = action.optString("url");
        String method = action.optString("method", "GET").toUpperCase(Locale.US);
        if (!method.equals("GET") && !method.equals("POST") && !method.equals("PUT") && !
                method.equals("DELETE"))
                throw new Exception("Unsupported adapter HTTP method.");
        JSONObject supplied = args == null ? new JSONObject():new JSONObject(args.toString());
        JSONObject remaining = new JSONObject(supplied.toString());
        java.util.regex.Matcher pathMatcher = java.util.regex.Pattern.compile(
                "\\{([A-Za-z0-9_-]+)\\}").matcher(endpoint);
        StringBuffer resolved = new StringBuffer();
        while (pathMatcher.find()) {
            String parameter = pathMatcher.group(1);
            if (!supplied.has(parameter))throw new Exception("Missing adapter path parameter: "+
                    parameter);
            String value = String.valueOf(supplied.opt(parameter));
            String encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20");
            pathMatcher.appendReplacement(resolved, java.util.regex.Matcher.quoteReplacement(encoded));
            remaining.remove(parameter);
        }
        pathMatcher.appendTail(resolved);
        endpoint = resolved.toString();
        if ("GET".equals(method) && remaining.length()>0) {
            StringBuilder query = new StringBuilder();
            java.util.Iterator<String> iterator = remaining.keys();
            while (iterator.hasNext()) {
                String key = iterator.next();
                if (query.length()>0)query.append("&");
                query.append(URLEncoder.encode(key, "UTF-8")).append("=")
                        .append(URLEncoder.encode(String.valueOf(remaining.opt(key)), "UTF-8"));
            }
            endpoint += (endpoint.contains("?") ? "&":"?")+query;
        }
        URL url = new URL(endpoint);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null)throw new
                Exception(("Only HTTPS adapter endpoints without embedded user informati" +
                "on are allowed."));
        if (isPrivateHost(url.getHost()))throw new Exception(
                "Private or local adapter hosts are blocked.");
        HttpURLConnection connection = (HttpURLConnection)url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(25000);
            connection.setRequestMethod(method);
            connection.setRequestProperty("Accept", "application/json");
            if (credential != null && !credential.isEmpty()) {
                String header = action.optString("authHeader", "Authorization");
                if (!McpClient.isSafeCredentialHeader(header))throw new Exception(
                        "Invalid or reserved adapter authentication header.");
                connection.setRequestProperty(header, action.optString("authPrefix", "Bearer")+" "+
                        credential);
            }
            if ("POST".equals(method) || "PUT".equals(method) || "DELETE".equals(method)) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                try(OutputStream output = connection.getOutputStream()) {
                    output.write(remaining.toString().getBytes("UTF-8"));
                }
            }
            int code = connection.getResponseCode();
            String body = Store.readStream(code<400 ? connection.getInputStream()
                    :connection.getErrorStream(), 300000);
            if (code >= 400)throw new Exception("Adapter HTTP "+code+": "+body);
            return body;
        }  finally {
            connection.disconnect();
        }
    }
    private boolean isPrivateHost(String host)throws Exception {
        if ("localhost".equalsIgnoreCase(host) || host.endsWith(".local"))return true;
        for (InetAddress address:InetAddress.getAllByName(host))
                if (address.isAnyLocalAddress() || address.isLoopbackAddress() ||
                address.isLinkLocalAddress() || address.isSiteLocalAddress() ||
                address.isMulticastAddress() || (address instanceof java.net.Inet6Address && (
                address.getAddress()[0]&0xfe) == 0xfc))
                return true;
        return false;
    }
    private JSONObject fetchJson(String address)throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null)throw new
                Exception("HTTPS without embedded user information is required.");
        if (isPrivateHost(url.getHost()))throw new Exception("Private or local hosts are blocked.");
        HttpURLConnection connection = (HttpURLConnection)url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("User-Agent", "Chromium-Android");
            int code = connection.getResponseCode();
            if (code >= 300 && code<400)throw new Exception(
                    "Adapter manifest redirects are blocked.");
            if (code >= 400) {
                String errorBody = Store.readStream(connection.getErrorStream(), 12000);
                throw new Exception("Manifest server returned HTTP "+code+
                        (errorBody.isEmpty() ? ".":" · "+errorBody.substring(0,
                        Math.min(errorBody.length(), 240))));
            }
            String body = Store.readStream(connection.getInputStream(), 500000);
            String trimmed = body == null ? "":body.trim();
            String contentType = connection.getContentType();
            if (trimmed.startsWith("<") || (contentType != null &&
                    contentType.toLowerCase(Locale.US).contains("text/html"))) {
                String pageTitle = "";
                java.util.regex.Matcher title = java.util.regex.Pattern.compile(
                        "(?is)<title[^>]*>(.*?)</title>").matcher(trimmed);
                if (title.find())pageTitle = title.group(1).replaceAll("\\s+", " ").trim();
                throw new Exception("This link returned an HTML webpage"+
                        (pageTitle.isEmpty() ? "":" (“"+pageTitle+"”)")+
                        ", not a Chromium JSON plugin manifest. Choose a direct HTTPS URL to a raw .json manifest.");
            }
            try {
                JSONObject parsed = new JSONObject(trimmed);
                if (!parsed.has("id") || !parsed.has("actions"))
                    throw new Exception("JSON response is not a supported REST adapter manifest: required id and actions fields are missing.");
                return parsed;
            } catch (org.json.JSONException invalidJson) {
                throw new Exception("The URL did not return valid JSON. Use a direct HTTPS link to a JSON plugin manifest.");
            }
        }  finally {
            connection.disconnect();
        }
    }
}

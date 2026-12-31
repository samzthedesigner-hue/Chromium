package com.chromium.agent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
/** Streamable-HTTP MCP client. No remote plugin code is downloaded or executed locally. */
        public final class McpClient {
    private static final AtomicInteger IDS = new AtomicInteger(1);
    private static final String CURRENT_PROTOCOL = "2026-07-28";
    private static final String[] LEGACY_PROTOCOLS = {
        "2025-11-25", "2025-06-18", "2025-03-26"
    };
    private McpClient() {
    }
    public static JSONArray discover(String query)throws Exception {
        if (query == null || query.trim().length()<3)throw new Exception(
                "Enter at least three characters to search the MCP catalogue.");
        String address = "https://registry.modelcontextprotocol.io/v0.1/servers?search="+
                URLEncoder.encode(query.trim(), "UTF-8")+"&version=latest&limit=30";
        JSONObject response = getJson(address);
        JSONArray servers = response.optJSONArray("servers"), results = new JSONArray();
        if (servers == null)return results;
        for (int i = 0; i<servers.length(); i++) {
            JSONObject entry = servers.optJSONObject(i);
            if (entry == null)continue;
            JSONObject server = entry.optJSONObject("server");
            if (server == null)continue;
            JSONObject meta = entry.optJSONObject("_meta");
            JSONObject official = meta == null ? null:meta.optJSONObject(
                    "io.modelcontextprotocol.registry/official");
            if (official != null && ! "active".equalsIgnoreCase(official.optString("status",
                    "active")))continue;
            JSONArray remotes = server.optJSONArray("remotes");
            if (remotes == null || remotes.length() == 0)continue;
            for (int j = 0; j<remotes.length(); j++) {
                JSONObject remote = remotes.optJSONObject(j);
                if (remote == null)continue;
                String type = remote.optString("type", "").toLowerCase(Locale.US);
                String endpoint = remote.optString("url", "").trim();
                JSONObject urlVariables = remote.optJSONObject("variables");
                if (!"streamable-http".equals(type) || endpoint.contains("{") || endpoint.contains(
                        "}") ||
                        (urlVariables != null && urlVariables.length()>0) || !validPublicHttps(
                        endpoint))continue;
                JSONArray remoteHeaders = remote.optJSONArray("headers");
                boolean unsupportedHeaderTemplate = false;
                if (remoteHeaders != null)for (int h = 0; h<remoteHeaders.length(); h++) {
                    JSONObject header = remoteHeaders.optJSONObject(h);
                    if (header != null) {
                        JSONObject variables = header.optJSONObject("variables");
                        if (variables != null && variables.length()>0) {
                            unsupportedHeaderTemplate = true;
                            break;
                        }
                    }
                }
                if (unsupportedHeaderTemplate)continue;
                results.put(new JSONObject().put("kind", "mcp").put("title", server.optString(
                        "title", server.optString("name", "MCP server")))
                        .put("description", server.optString("description", "")).put("registry_name",
                        server.optString("name", ""))
                        .put("version", server.optString("version", "latest")).put("url", endpoint)
                        .put("supported_protocol_versions", remote.optJSONArray(
                        "supportedProtocolVersions") == null ? new JSONArray():remote.optJSONArray(
                        "supportedProtocolVersions"))
                        .put("headers", safeHeaders(remote.optJSONArray("headers")) )
                        .put("registry_url",
                        "https://registry.modelcontextprotocol.io/v0.1/servers/"+URLEncoder.encode(
                        server.optString("name", ""), "UTF-8")+"/versions/latest"));
            }
        }
        return results;
    }
    public static JSONArray listTools(JSONObject manifest, String credential)throws Exception {
        java.util.HashMap<String, String> headers = new java.util.HashMap<>();
        if (credential != null && !credential.isEmpty()) {
            String header = manifest.optString("authHeader", "Authorization"), prefix =
                    manifest.optString("authPrefix", "Bearer");
            headers.put(header, prefix.isEmpty() ? credential:prefix+" "+credential);
        }
        return listTools(manifest, headers);
    }
    public static JSONArray listTools(JSONObject manifest, java.util.Map<String, String> credentials)
            throws Exception {
        Session session = initialize(manifest, credentials);
        try {
            JSONArray tools = new JSONArray();
            String cursor = null;
            for (int page = 0; page<5; page++) {
                JSONObject params = new JSONObject();
                if (cursor != null)params.put("cursor", cursor);
                if (CURRENT_PROTOCOL.equals(session.protocol))params.put("_meta", metadata(
                        session.protocol));
                JSONObject result = request(manifest, credentials, session, "tools/list", params,
                        true);
                JSONArray pageTools = result.optJSONArray("tools");
                if (pageTools != null)for (int i = 0; i<pageTools.length() && tools.length()<200; i
                        ++) {
                    JSONObject tool = pageTools.optJSONObject(i);
                    if (tool != null && isValidToolDefinition(tool))tools.put(tool);
                }
                cursor = result.optString("nextCursor", null);
                if (cursor == null || cursor.isEmpty())break;
            }
            return tools;
        } finally {
            closeSession(manifest, credentials, session);
        }
    }
    public static String callTool(JSONObject manifest, String credential, String toolName,
            JSONObject arguments)throws Exception {
        java.util.HashMap<String, String> headers = new java.util.HashMap<>();
        if (credential != null && !credential.isEmpty()) {
            String header = manifest.optString("authHeader", "Authorization"), prefix =
                    manifest.optString("authPrefix", "Bearer");
            headers.put(header, prefix.isEmpty() ? credential:prefix+" "+credential);
        }
        return callTool(manifest, headers, toolName, arguments);
    }
    public static String callTool(JSONObject manifest, java.util.Map<String, String> credentials,
            String toolName, JSONObject arguments)throws Exception {
        Session session = initialize(manifest, credentials);
        try {
            JSONObject callArguments = arguments == null ? new JSONObject():arguments;
            JSONObject params = new JSONObject().put("name", toolName).put("arguments",
                    callArguments);
            if (CURRENT_PROTOCOL.equals(session.protocol))params.put("_meta", metadata(
                    session.protocol));
            JSONObject result;
            try {
                result = request(manifest, buildToolCallHeaders(credentials, findToolSchema(manifest,
                        toolName), callArguments, session), session, "tools/call", params, true);
            } catch (Exception firstFailure) {
                if (!CURRENT_PROTOCOL.equals(session.protocol) || !isHeaderMismatch(firstFailure))
                        throw firstFailure;
                JSONArray refreshed = listTools(manifest, credentials);
                manifest.put("tools", refreshed);
                JSONObject refreshedSchema = findToolSchema(manifest, toolName);
                if (refreshedSchema == null)throw new Exception((
                        "The MCP server changed or removed this tool. Refresh the plu" +
                        "gin and try again."));
                result = request(manifest, buildToolCallHeaders(credentials, refreshedSchema,
                        callArguments, session), session, "tools/call", params, true);
            }
            if ("input_required".equals(result.optString("resultType")))throw new Exception((
                    "This MCP tool requires an interactive multi-round-trip input" +
                    " exchange that Chromium does not yet support. Ask the user t" +
                    "o provide the missing values through the tool's normal argum" +
                    "ents or use another tool."));
            if ("task".equals(result.optString("resultType")) || result.has("taskId") ||
                    result.optJSONObject("task") != null)throw new Exception((
                    "This MCP server started an asynchronous remote task. Chromiu" +
                    "m currently manages its own background tasks but does not ye" +
                    "t poll remote MCP task IDs; do not report this remote operat" +
                    "ion as completed."));
            if (result.optBoolean("isError", false))throw new Exception(renderContent(
                    result.optJSONArray("content")));
            JSONObject structured = result.optJSONObject("structuredContent");
            if (structured != null)return structured.toString(2);
            return renderContent(result.optJSONArray("content"));
        } finally {
            closeSession(manifest, credentials, session);
        }
    }
    private static Session initialize(JSONObject manifest, java.util.Map<String, String> credentials)
            throws Exception {
        JSONArray advertised = manifest.optJSONArray("supportedProtocolVersions");
        boolean hasAdvertised = advertised != null && advertised.length()>0;
        boolean modernAllowed = !hasAdvertised || contains(advertised, CURRENT_PROTOCOL);
        if (modernAllowed) {
            LAST_SESSION.set("");
            try {
                JSONObject params = new JSONObject().put("_meta", metadata(CURRENT_PROTOCOL));
                JSONObject discovery = request(manifest, credentials, new Session("",
                        CURRENT_PROTOCOL), "server/discover", params, true);
                JSONArray supported = discovery.optJSONArray("supportedVersions");
                if (supported == null || !contains(supported, CURRENT_PROTOCOL))
                        throw new Exception("MCP server does not advertise protocol "+
                        CURRENT_PROTOCOL+".");
                return new Session("", CURRENT_PROTOCOL);
            } catch (Exception statelessFailure) {
                if (!isProtocolNegotiationFailure(statelessFailure))throw statelessFailure;
            }
        }
        java.util.ArrayList<String> candidates = new java.util.ArrayList<>();
        if (hasAdvertised) {
            for (String candidate:LEGACY_PROTOCOLS)if (contains(advertised, candidate))
                    candidates.add(candidate);
        } else {
            for (String candidate:LEGACY_PROTOCOLS)candidates.add(candidate);
        }
        if (candidates.isEmpty())throw new Exception((
                "The MCP server does not advertise a supported Streamable HTT" +
                "P protocol version."));
        Exception last = null;
        for (String candidate:candidates) {
            LAST_SESSION.set("");
            try {
                JSONObject params = new JSONObject().put("protocolVersion", candidate)
                        .put("capabilities", new JSONObject())
                        .put("clientInfo", new JSONObject().put("name", "Chromium Android").put(
                        "version", "3.9.0"));
                JSONObject result = request(manifest, credentials, new Session("", ""), "initialize",
                        params, true);
                String version = result.optString("protocolVersion", candidate);
                if (!isLegacyProtocol(version))throw new Exception(
                        "Unsupported MCP protocol version: "+version);
                if (hasAdvertised && !contains(advertised, version))throw new Exception(
                        "MCP server selected an unadvertised protocol version: "+version);
                Session initialized = new Session(LAST_SESSION.get(), version);
                notifyInitialized(manifest, credentials, initialized);
                return initialized;
            } catch (Exception failure) {
                last = failure;
                if (!isProtocolNegotiationFailure(failure))throw failure;
            }
        }
        throw last == null ? new Exception("MCP protocol negotiation failed."):last;
    }
    private static boolean contains(JSONArray values, String wanted) {
        if (values == null || wanted == null)return false;
        for (int i = 0; i<values.length(); i++)if (wanted.equals(values.optString(i)))return true;
        return false;
    }
    private static boolean isLegacyProtocol(String version) {
        for (String candidate:LEGACY_PROTOCOLS)if (candidate.equals(version))return true;
        return false;
    }
    private static boolean isProtocolNegotiationFailure(Exception error) {
        String message = error == null ? "":String.valueOf(error.getMessage()).toLowerCase(Locale.US);
        return message.contains("unsupported protocol") || message.contains(
                "unsupportedprotocolversion") ||
                message.contains("mcp -32022") || message.contains("mcp -32601") || message.contains
                ("method not found") ||
                message.contains("unknown method") || message.contains("mcp http 400") ||
                message.contains("mcp http 404") || message.contains("mcp http 405") ||
                message.contains("mcp http 501") ||
                message.contains("does not advertise protocol");
    }
    private static JSONObject metadata(String protocol)throws Exception {
        return new JSONObject().put("io.modelcontextprotocol/protocolVersion", protocol)
                .put("io.modelcontextprotocol/clientCapabilities", new JSONObject())
                .put("io.modelcontextprotocol/clientInfo", new JSONObject().put("name",
                "Chromium Android").put("version", "3.9.0"));
    }
    private static java.util.Map<String, String> buildToolCallHeaders(java.util.Map<String, String>
            credentials, JSONObject schema,
            JSONObject arguments, Session session)throws Exception {
        java.util.HashMap<String, String> headers = new java.util.HashMap<>();
        if (credentials != null)headers.putAll(credentials);
        if (CURRENT_PROTOCOL.equals(session.protocol) && schema != null) {
            java.util.Map<String, String> routed = parameterHeaders(schema, arguments);
            for (java.util.Map.Entry<String, String> header:routed.entrySet()) {
                for (String existing:headers.keySet())if (existing.equalsIgnoreCase(header.getKey()))
                        throw new Exception(
                        "An MCP parameter header conflicts with a Vault credential header: "+
                        header.getKey());
                headers.put(header.getKey(), header.getValue());
            }
        }
        return headers;
    }
    private static boolean isHeaderMismatch(Exception failure) {
        String message = failure == null ? "":String.valueOf(failure.getMessage()).toLowerCase(
                Locale.US);
        return message.contains("header mismatch") || message.contains("headermismatch") ||
                message.contains("mcp -32001") || message.contains("mcp -32020");
    }
    private static JSONObject findToolSchema(JSONObject manifest, String name) {
        JSONArray tools = manifest.optJSONArray("tools");
        if (tools == null)return null;
        for (int i = 0; i<tools.length(); i++) {
            JSONObject tool = tools.optJSONObject(i);
            if (tool != null && name.equals(tool.optString("name")))return tool.optJSONObject(
                    "inputSchema");
        }
        return null;
    }
    /** Builds 2026 MCP x-mcp-header transport headers from the cached tool schema. */
            public static java.util.Map<String, String> parameterHeaders(JSONObject schema,
            JSONObject arguments)throws Exception {
        java.util.LinkedHashMap<String, String> result = new java.util.LinkedHashMap<>();
        collectParameterHeaders(schema, arguments == null ? new JSONObject():arguments, result);
        return result;
    }
    private static void collectParameterHeaders(JSONObject schema, JSONObject arguments,
            java.util.Map<String, String> result)throws Exception {
        if (schema == null || arguments == null)return;
        JSONObject properties = schema.optJSONObject("properties");
        if (properties == null)return;
        java.util.Iterator<String> keys = properties.keys();
        while (keys.hasNext()) {
            String propertyName = keys.next();
            JSONObject property = properties.optJSONObject(propertyName);
            if (property == null || !arguments.has(propertyName) || arguments.isNull(propertyName))
                    continue;
            Object value = arguments.opt(propertyName);
            String declaredType = property.optString("type", "");
            String headerName = property.optString("x-mcp-header", "").trim();
            if (!headerName.isEmpty()) {
                if (!isHttpToken(headerName))throw new Exception(
                        "Invalid x-mcp-header name in the MCP tool schema.");
                if (!"string".equals(declaredType) && !"integer".equals(declaredType) && !"boolean"
                        .equals(declaredType))
                        throw new Exception((
                        "MCP x-mcp-header is supported only for string, integer and b" +
                        "oolean parameters."));
                String encoded = encodeParameterHeaderValue(value, declaredType);
                String key = "Mcp-Param-"+headerName, previous = null;
                for (java.util.Map.Entry<String, String> entry:result.entrySet())if (entry.getKey()
                        .equalsIgnoreCase(key))previous = entry.getValue();
                if (previous != null && !previous.equals(encoded))throw new Exception(
                        "Multiple MCP parameters map to the same HTTP header: "+key);
                result.put(key, encoded);
            } else if ("object".equals(declaredType) && value instanceof JSONObject) {
                collectParameterHeaders(property, (JSONObject)value, result);
            } else if ("array".equals(declaredType) && value instanceof JSONArray) {
                JSONObject items = property.optJSONObject("items");
                if (items != null && "object".equals(items.optString("type"))) {
                    JSONArray values = (JSONArray)value;
                    for (int i = 0; i<values.length(); i++)if (values.opt(i) instanceof JSONObject)
                            collectParameterHeaders(items, values.getJSONObject(i), result);
                }
            }
        }
    }
    public static String encodeParameterHeaderValue(Object value, String declaredType)throws
            Exception {
        if (value == null || value == JSONObject.NULL)throw new Exception(
                "MCP parameter header value is missing.");
        String text;
        if ("string".equals(declaredType) && value instanceof String)text = (String)value;
        else if ("boolean".equals(declaredType) && value instanceof Boolean)text = ((Boolean)value)
                ? "true":"false";
        else if ("integer".equals(declaredType) && value instanceof Number) {
            java.math.BigDecimal number = new java.math.BigDecimal(value.toString())
                    .stripTrailingZeros();
            java.math.BigDecimal safe = new java.math.BigDecimal("9007199254740991");
            if (number.scale()>0 || number.abs().compareTo(safe)>0)throw new Exception(
                    "MCP integer header values must be safe JavaScript integers.");
            text = number.toPlainString();
        } else throw new Exception(("MCP parameter header value does not match its declared primi" +
                "tive type."));
        byte[] utf8 = text.getBytes("UTF-8");
        if (utf8.length>8192)throw new Exception(
                "MCP parameter header value exceeds the 8 KB limit.");
        boolean unsafe = text.startsWith(" ") || text.endsWith(" ") || (text.startsWith("=?base64?")
                && text.endsWith("?="));
        for (int i = 0; i<text.length(); i++) {
            char ch = text.charAt(i);
            if (ch<0x20 || ch>0x7e) {
                unsafe = true;
                break;
            }
        }
        if (!unsafe)return text;
        return "=?base64?"+android.util.Base64.encodeToString(utf8, android.util.Base64.NO_WRAP)+
                "?=";
    }
    /** Reduces remote JSON Schema to the portable subset accepted by Groq function tools. */
            public static JSONObject modelSchema(JSONObject input)throws Exception {
        JSONObject normalized = normalizeSchema(input, 0, true);
        if (!"object".equals(normalized.optString("type")))return new JSONObject().put("type",
                "object").put("properties", new JSONObject()).put("additionalProperties", false);
        return normalized;
    }
    private static JSONObject normalizeSchema(JSONObject source, int depth, boolean root)throws
            Exception {
        if (depth>6)return new JSONObject().put("type", "string").put("description",
                "Nested schema omitted at the supported depth limit.");
        JSONObject input = source == null ? new JSONObject():source;
        String type = "";
        Object typeValue = input.opt("type");
        if (typeValue instanceof String)type = (String)typeValue;
        else if (typeValue instanceof JSONArray) {
            JSONArray types = (JSONArray)typeValue;
            for (int i = 0; i<types.length(); i++) {
                String candidate = types.optString(i);
                if (!"null".equals(candidate) && isSchemaType(candidate)) {
                    type = candidate;
                    break;
                }
            }
        }
        if (!isSchemaType(type)) {
            if (input.optJSONObject("properties") != null)type = "object";
            else if (input.optJSONObject("items") != null)type = "array";
            else if (input.optJSONArray("enum") != null && input.optJSONArray("enum").length()>0) {
                Object first = input.optJSONArray("enum").opt(0);
                type = first instanceof Number ? "number":first instanceof Boolean ? "boolean":
                        "string";
            } else {
                JSONArray alternatives = input.optJSONArray("oneOf");
                if (alternatives == null)alternatives = input.optJSONArray("anyOf");
                if (alternatives != null && alternatives.length()>0) {
                    JSONObject first = alternatives.optJSONObject(0);
                    type = first == null ? "string":first.optString("type", "string");
                }
                else type = root ? "object":"string";
            }
        }
        if (root)type = "object";
        JSONObject out = new JSONObject().put("type", type);
        String description = input.optString("description", "");
        if (!description.isEmpty())out.put("description", description.substring(0, Math.min(500,
                description.length())));
        JSONArray enumeration = input.optJSONArray("enum");
        if (enumeration != null && enumeration.length()>0 && enumeration.length() <= 100) {
            JSONArray safe = new JSONArray();
            for (int i = 0; i<enumeration.length(); i++) {
                Object value = enumeration.opt(i);
                if (value == JSONObject.NULL || value instanceof String || value instanceof Number
                        || value instanceof Boolean)safe.put(value);
            }
            if (safe.length()>0)out.put("enum", safe);
        }
        Object defaultValue = input.opt("default");
        if (defaultValue instanceof String || defaultValue instanceof Number || defaultValue
                instanceof Boolean)out.put("default", defaultValue);
        if ("object".equals(type)) {
            JSONObject properties = input.optJSONObject("properties"), safeProperties = new
                    JSONObject();
            if (properties != null) {
                java.util.Iterator<String> keys = properties.keys();
                int count = 0;
                while (keys.hasNext() && count<50) {
                    String key = keys.next();
                    JSONObject property = properties.optJSONObject(key);
                    if (key.isEmpty() || key.length()>128 || property == null)continue;
                    safeProperties.put(key, normalizeSchema(property, depth+1, false));
                    count++;
                }
            }
            out.put("properties", safeProperties).put("additionalProperties", false);
            JSONArray required = input.optJSONArray("required");
            if (required != null) {
                JSONArray safeRequired = new JSONArray();
                for (int i = 0; i<required.length(); i++) {
                    String key = required.optString(i);
                    if (safeProperties.has(key) && !contains(safeRequired, key))safeRequired.put(key);
                }
                if (safeRequired.length()>0)out.put("required", safeRequired);
            }
        } else if ("array".equals(type)) {
            JSONObject items = input.optJSONObject("items");
            out.put("items", normalizeSchema(items, depth+1, false));
            copyNumber(input, out, "minItems");
            copyNumber(input, out, "maxItems");
            if (input.optBoolean("uniqueItems", false))out.put("uniqueItems", true);
        } else if ("string".equals(type)) {
            String format = input.optString("format", "");
            if ("date".equals(format) || "date-time".equals(format) || "time".equals(format) ||
                    "email".equals(format) || "uri".equals(format) || "uuid".equals(format) ||
                    "hostname".equals(format) || "ipv4".equals(format) || "ipv6".equals(format))
                    out.put("format", format);
            copyNumber(input, out, "minLength");
            copyNumber(input, out, "maxLength");
            String pattern = input.optString("pattern", "");
            if (!pattern.isEmpty() && pattern.length() <= 256)out.put("pattern", pattern);
        } else if ("number".equals(type) || "integer".equals(type)) {
            copyNumber(input, out, "minimum");
            copyNumber(input, out, "maximum");
            copyNumber(input, out, "exclusiveMinimum");
            copyNumber(input, out, "exclusiveMaximum");
            copyNumber(input, out, "multipleOf");
        }
        return out;
    }
    private static boolean isSchemaType(String type) {
        return "object".equals(type) || "array".equals(type) || "string".equals(type) || "number"
                .equals(type) || "integer".equals(type) || "boolean".equals(type);
    }
    private static void copyNumber(JSONObject source, JSONObject target, String key)throws Exception {
        Object value = source.opt(key);
        if (value instanceof Number) {
            double number = ((Number)value).doubleValue();
            if (Double.isFinite(number))target.put(key, value);
        }
    }
    public static boolean isSafeCredentialHeader(String header) {
        if (header == null || !header.matches("[A-Za-z0-9-]{1,64}"))return false;
        String value = header.toLowerCase(Locale.US);
        String[] reserved = {
            "host", "connection", "content-length", "transfer-encoding", "content-type", "accept",
                    "accept-encoding", "user-agent", "origin", "referer", "cookie", "set-cookie",
                    "proxy-authorization", "te", "trailer", "upgrade", "mcp-method", "mcp-name",
                    "mcp-protocol-version", "mcp-session-id", "mcp-client-session-id"
        };
        for (String item:reserved)if (item.equals(value))return false;
        return !value.startsWith("mcp-param-");
    }
    private static boolean hasControlCharacters(String value) {
        if (value == null)return true;
        for (int i = 0; i<value.length(); i++) {
            char ch = value.charAt(i);
            if (ch<0x20 || ch == 0x7f)return true;
        }
        return false;
    }
    public static boolean isValidToolDefinition(JSONObject tool) {
        if (tool == null)return false;
        String name = tool.optString("name");
        JSONObject schema = tool.optJSONObject("inputSchema");
        if (name == null || name.trim().isEmpty() || name.length()>128 || hasControlCharacters(name)
                || schema == null || !"object".equals(schema.optString("type", "object")) ||
                schema.toString().length()>20000)return false;
        JSONObject properties = schema.optJSONObject("properties");
        if (properties != null && properties.length()>50)return false;
        JSONArray required = schema.optJSONArray("required");
        if (required != null)for (int i = 0; i<required.length(); i++)if (properties == null || !
                properties.has(required.optString(i)))return false;
        return validateHeaderAnnotations(schema, new java.util.HashSet<String>(), 0);
    }
    private static boolean validateHeaderAnnotations(JSONObject schema, java.util.Set<String> seen,
            int depth) {
        if (schema == null)return true;
        if (depth>8)return false;
        JSONObject properties = schema.optJSONObject("properties");
        if (properties == null)return true;
        java.util.Iterator<String> keys = properties.keys();
        while (keys.hasNext()) {
            JSONObject property = properties.optJSONObject(keys.next());
            if (property == null)continue;
            if (property.has("x-mcp-header")) {
                String header = property.optString("x-mcp-header", "").trim();
                String type = property.optString("type", "");
                if (!isHttpToken(header) || (!"string".equals(type) && !"integer".equals(type) && !
                        "boolean".equals(type)))return false;
                if (!seen.add(header.toLowerCase(Locale.US)))return false;
            }
            String type = property.optString("type", "");
            if ("object".equals(type) && !validateHeaderAnnotations(property, seen, depth+1))return
                    false;
            if ("array".equals(type)) {
                JSONObject items = property.optJSONObject("items");
                if (items != null && "object".equals(items.optString("type")) && !
                        validateHeaderAnnotations(items, seen, depth+1))return false;
            }
        }
        return true;
    }
    private static boolean isHttpToken(String value) {
        if (value == null || value.isEmpty())return false;
        String punctuation = "!#$%&'*+-.^_|~";
        for (int i = 0; i<value.length(); i++) {
            char ch = value.charAt(i);
            if ((ch >= '0' && ch <= '9') || (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z') ||
                    punctuation.indexOf(ch) >= 0 || ch == 96)continue;
            return false;
        }
        return true;
    }
    private static boolean isMcpParamHeader(String value) {
        return value != null && value.regionMatches(true, 0, "Mcp-Param-", 0, 10) && isHttpToken(
                value.substring(10));
    }
    private static final ThreadLocal<String> LAST_SESSION = new ThreadLocal<>();
    private static void closeSession(JSONObject manifest, java.util.Map<String, String> credentials,
            Session session) {
        if (session == null || session.id.isEmpty() || CURRENT_PROTOCOL.equals(session.protocol))
                return;
        try {
            String endpoint = manifest.optString("url");
            if (!validPublicHttps(endpoint))return;
            URL url = new URL(endpoint);
            HttpURLConnection c = (HttpURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(3000);
            c.setReadTimeout(3000);
            c.setRequestMethod("DELETE");
            c.setRequestProperty("Mcp-Session-Id", session.id);
            c.setRequestProperty("MCP-Protocol-Version", session.protocol);
            if (credentials != null)for (java.util.Map.Entry<String, String>
                    entry:credentials.entrySet())c.setRequestProperty(entry.getKey(), entry.getValue
                    ());
            c.getResponseCode();
            c.disconnect();
        } catch (Exception ignored) {
        }
    }
    private static void notifyInitialized(JSONObject manifest, java.util.Map<String, String>
            credentials, Session session)throws Exception {
        request(manifest, credentials, session, "notifications/initialized", new JSONObject(), false);
    }
    private static JSONObject request(JSONObject manifest, java.util.Map<String, String> credentials,
            Session session,
            String method, JSONObject params, boolean hasParams)throws Exception {
        String endpoint = manifest.optString("url", "");
        if (!validPublicHttps(endpoint))throw new Exception(
                "MCP endpoint must be a public HTTPS URL.");
        URL url = new URL(endpoint);
        HttpURLConnection connection = (HttpURLConnection)url.openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(45000);
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "application/json, text/event-stream");
            connection.setRequestProperty("User-Agent", "Chromium-Android/3.9.0");
            connection.setRequestProperty("Mcp-Method", method);
            if (params != null) {
                String routedName = params.optString("name", params.optString("uri", ""));
                if (!routedName.isEmpty())connection.setRequestProperty("Mcp-Name", routedName);
            }
            if (!session.protocol.isEmpty())connection.setRequestProperty("MCP-Protocol-Version",
                    session.protocol);
            if (!session.id.isEmpty())connection.setRequestProperty("Mcp-Session-Id", session.id);
            if (credentials != null)for (java.util.Map.Entry<String, String>
                    entry:credentials.entrySet()) {
                if (!isSafeCredentialHeader(entry.getKey()) && !(CURRENT_PROTOCOL.equals(
                        session.protocol) && "tools/call".equals(method) && isMcpParamHeader(
                        entry.getKey())) || entry.getValue() == null || entry.getValue().length()>
                        8192 || entry.getValue().indexOf('\r') >= 0 || entry.getValue().indexOf('\n')
                        >= 0)
                        throw new Exception("Invalid MCP authentication header.");
                connection.setRequestProperty(entry.getKey(), entry.getValue());
            }
            JSONObject body = new JSONObject().put("jsonrpc", "2.0").put("method", method);
            if (!method.startsWith("notifications/"))body.put("id", IDS.getAndIncrement());
            if (hasParams)body.put("params", params == null ? new JSONObject():params);
            try(OutputStream output = connection.getOutputStream()) {
                output.write(body.toString().getBytes("UTF-8"));
            }
            int status = connection.getResponseCode();
            if (status == 401 || status == 403)throw new Exception((
                    "MCP server requires authentication. Bind a compatible token " +
                    "in Chromium Vault."));
            if (status >= 300 && status<400)throw new Exception(
                    "MCP endpoint redirect blocked for security.");
            if (status == 202) {
                if (method.startsWith("notifications/"))return new JSONObject();
                throw new Exception("MCP server returned HTTP 202 without a response to "+method+".");
            }
            if (method.startsWith("notifications/") && status<300)return new JSONObject();
            if (status >= 400)throw new Exception("MCP HTTP "+status+": "+read(
                    connection.getErrorStream(), 500000));
            String sessionId = connection.getHeaderField("MCP-Session-Id");
            if (sessionId != null && !sessionId.isEmpty())LAST_SESSION.set(sessionId);
            String response = read(connection.getInputStream(), 2000000);
            JSONObject envelope = parseJsonOrSse(response);
            JSONObject error = envelope.optJSONObject("error");
            if (error != null)throw new Exception("MCP "+error.optInt("code")+": "+error.optString(
                    "message", "Request failed"));
            JSONObject result = envelope.optJSONObject("result");
            if (result == null)throw new Exception("MCP server returned no JSON-RPC result.");
            return result;
        } finally {
            connection.disconnect();
        }
    }
    private static JSONObject parseJsonOrSse(String response)throws Exception {
        String text = response == null ? "":response.trim();
        if (text.startsWith("{"))return new JSONObject(text);
        String[] lines = text.split("\\r?\\n");
        JSONObject last = null;
        StringBuilder data = new StringBuilder();
        for (String line:lines) {
            if (line.startsWith("data:")) {
                if (data.length()>0)data.append('\n');
                data.append(line.substring(5).trim());
            }
            else if (line.isEmpty() && data.length()>0) {
                try {
                    last = new JSONObject(data.toString());
                } catch (Exception ignored) {
                }
                data.setLength(0);
            }
        }
        if (data.length()>0)try {
            last = new JSONObject(data.toString());
        } catch (Exception ignored) {
        }
        if (last == null)throw new Exception("MCP server returned an unsupported response format.");
        return last;
    }
    private static String renderContent(JSONArray content)throws Exception {
        if (content == null || content.length() == 0)return
                "MCP tool completed without text output.";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i<content.length(); i++) {
            JSONObject item = content.optJSONObject(i);
            if (item == null)continue;
            String type = item.optString("type");
            if ("text".equals(type)) {
                if (out.length()>0)out.append('\n');
                out.append(item.optString("text", ""));
            }
            else if ("resource".equals(type)) {
                JSONObject resource = item.optJSONObject("resource");
                if (resource != null) {
                    if (out.length()>0)out.append('\n');
                    out.append(resource.optString("text", resource.optString("uri", "")));
                }
            }
            else if ("image".equals(type)) {
                if (out.length()>0)out.append('\n');
                out.append(("[MCP tool returned an image resource; image payload omitted " +
                        "from text response.]"));
            }
        }
        return out.length() == 0 ? content.toString():out.toString();
    }
    private static JSONArray safeHeaders(JSONArray input)throws Exception {
        JSONArray output = new JSONArray();
        if (input == null)return output;
        for (int i = 0; i<input.length() && output.length()<20; i++) {
            JSONObject header = input.optJSONObject(i);
            if (header == null)continue;
            String name = header.optString("name", "").trim();
            if (!isSafeCredentialHeader(name))continue;
            JSONObject safe = new JSONObject().put("name", name)
                    .put("description", header.optString("description", "").substring(0, Math.min(
                    200, header.optString("description", "").length())))
                    .put("isRequired", header.optBoolean("isRequired", false))
                    .put("isSecret", header.optBoolean("isSecret", true));
            output.put(safe);
        }
        return output;
    }
    private static JSONObject getJson(String address)throws Exception {
        if (!validPublicHttps(address))throw new Exception(
                "Only public HTTPS registry endpoints are allowed.");
        HttpURLConnection connection = (HttpURLConnection)new URL(address).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(12000);
            connection.setReadTimeout(25000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "Chromium-Android/3.9.0");
            int code = connection.getResponseCode();
            if (code >= 300 && code<400)throw new Exception("Registry redirects are blocked.");
            if (code >= 400)throw new Exception("MCP registry HTTP "+code+": "+read(
                    connection.getErrorStream(), 300000));
            return new JSONObject(read(connection.getInputStream(), 1000000));
        } finally {
            connection.disconnect();
        }
    }
    private static boolean validPublicHttps(String address) {
        try {
            URL url = new URL(address);
            if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getUserInfo() != null ||
                    url.getHost().isEmpty())return false;
            String host = url.getHost().toLowerCase(Locale.US);
            if ("localhost".equals(host) || host.endsWith(".local"))return false;
            for (InetAddress ip:InetAddress.getAllByName(host))
                    if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress()
                    || ip.isSiteLocalAddress() || ip.isMulticastAddress() || (ip instanceof
                    java.net.Inet6Address && (ip.getAddress()[0]&0xfe) == 0xfc))return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }
    private static String read(InputStream input, int max)throws Exception {
        if (input == null)return "";
        try(InputStream in = input; java.io.ByteArrayOutputStream out = new
                java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size()+n>max)throw new Exception("MCP response exceeds the size limit.");
                out.write(buffer, 0, n);
            }
            return out.toString("UTF-8");
        }
    }
    private static final class Session {
        final String id, protocol;
        Session(String id, String protocol) {
            this.id = id == null ? "":id;
            this.protocol = protocol == null ? "":protocol;
        }
    }
}

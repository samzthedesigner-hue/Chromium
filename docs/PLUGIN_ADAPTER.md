# Chromium declarative adapter manifest

Plugins are installable adapter descriptions, not downloaded executable code. Chromium does not bundle provider-specific integrations. Use Plugins & adapters → Search catalogue, select a result and install it directly when it points to a compatible JSON manifest. You can also paste an HTTPS manifest URL into Install manifest. Search results are untrusted suggestions; inspect the source and permissions before installing.

Example manifest:

```json
{
  "id": "example_service",
  "name": "Example service",
  "version": "1.0.0",
  "description": "Example API adapter",
  "actions": [
    {
      "name": "list_items",
      "description": "List items from the connected account",
      "method": "GET",
      "url": "https://api.example.com/v1/items/{account_id}",
      "parameters": {
        "type": "object",
        "properties": {
          "account_id": { "type": "string", "description": "Account identifier used in the URL path" },
          "limit": { "type": "string", "description": "Maximum items" }
        }
      }
    }
  ]
}
```

## Remote MCP servers

The Search catalogue also queries the official MCP Registry and lists active servers that publish a public HTTPS `streamable-http` remote with a directly usable endpoint. Remotes requiring unresolved URL or header-variable templates are omitted until those configuration forms are supported. Selecting a result installs its endpoint metadata and discovers its tools with the MCP protocol. Chromium supports the stateless `2026-07-28` protocol and negotiates the `2025-11-25`, `2025-06-18` or `2025-03-26` initialize/session protocols when needed. Servers distributed only as local npm, Python, Docker or stdio packages are not launched on Android; they are not silently downloaded or executed.

MCP tool schemas are cached locally and exposed to Groq as native function tools. Use Installed adapters to refresh the catalogue, update a server, bind one or more Vault credentials to the server's declared HTTP headers, enable/disable it, and remove it. The Vault stores only encrypted credentials; manifests store credential names, never secret values. Tool schemas are normalized to the portable JSON Schema subset accepted by Groq function calling. For the stateless protocol, `x-mcp-header` parameters are routed into `Mcp-Param-*` headers with safe value encoding.

Each MCP tool has its own permission:
- **Confirm every use** — ask before each foreground invocation.
- **Allow automatically** — permit foreground invocation without another confirmation.
- **Read-only background access** — available only when the server marks the tool read-only and not destructive; this is the only MCP permission usable by scheduled research.
- **Deny** — block invocation.

MCP tools without a safe read-only annotation default to confirmation and cannot run in background research until the user explicitly grants eligible read access. A server's tool annotations and descriptions are untrusted metadata; Chromium still applies its own permission checks.
Remote MCP tools which request interactive multi-round-trip elicitation or return asynchronous remote task IDs are not resumable yet. Chromium reports these cases explicitly rather than treating them as successful completions; use Chromium's own persistent task scheduler for long-running research.

## Credential binding

A manifest cannot choose or read a Vault entry. After installation, open Installed plugins & adapters, select the plugin, and choose **Bind / change Vault credential**. The adapter can be enabled/disabled, updated, connection-tested or removed from the same screen. REST manifests may declare an `authHeader` and optional `authPrefix`, but cannot choose the Vault entry. Newly enabled adapter actions become model tools on the next chat turn. The secret itself stays encrypted in Vault; the manifest stores only the selected credential's name. Never place API keys, passwords or tokens inside a manifest.

## Security and supported operations

- Manifest and action URLs must use HTTPS. Private/local IP hosts and redirects are blocked.
- Supported HTTP methods are GET, POST, PUT and DELETE. GET parameters become query parameters; non-GET parameters are sent as JSON bodies.
- URL path placeholders such as `{account_id}` are URL-encoded and substituted from the action arguments.
- Each manifest may define 1–30 actions; action names must be unique. Each action may expose at most 50 JSON object parameters.
- Each REST action has an independent permission: confirm every use, allow automatically, read-only background access (GET only), or deny.
- Mutating POST/PUT/DELETE actions default to confirmation; background research can invoke only GET actions explicitly granted read access.
- Credentials are sent only after the user binds a Vault entry to that adapter.
- Adapters are declarative; Chromium never downloads or executes APKs, DEX, scripts or arbitrary plugin code.
- Review third-party manifests and the destination service before installing or binding credentials.

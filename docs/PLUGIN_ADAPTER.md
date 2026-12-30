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

## Credential binding

A manifest cannot choose or read a Vault entry. After installation, open Installed adapters, select the adapter, and choose **Bind / change Vault credential**. The adapter can be enabled/disabled or removed from the same screen. Newly enabled adapter actions become model tools on the next chat turn. The secret itself stays encrypted in Vault; the manifest stores only the selected credential's name. Never place API keys, passwords or tokens inside a manifest.

## Security and supported operations

- Manifest and action URLs must use HTTPS. Private/local IP hosts and redirects are blocked.
- Supported HTTP methods are GET, POST, PUT and DELETE. GET parameters become query parameters; non-GET parameters are sent as JSON bodies.
- URL path placeholders such as `{account_id}` are URL-encoded and substituted from the action arguments.
- Each manifest may define 1–30 actions; action names must be unique. Each action may expose at most 50 JSON object parameters.
- Mutating POST/PUT/DELETE actions require an in-app confirmation in foreground chats.
- Background research can invoke GET actions only.
- Credentials are sent only after the user binds a Vault entry to that adapter.
- Adapters are declarative; Chromium never downloads or executes APKs, DEX, scripts or arbitrary plugin code.
- Review third-party manifests and the destination service before installing or binding credentials.

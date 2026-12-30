# Chromium declarative adapter manifest

Plugins are installable adapter descriptions, not downloaded executable code. Chromium does not bundle provider-specific integrations. Search for a compatible adapter, review its HTTPS manifest, then paste the manifest URL into Plugins & adapters → Install manifest.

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
      "url": "https://api.example.com/v1/items",
      "parameters": {
        "type": "object",
        "properties": {
          "limit": { "type": "string", "description": "Maximum items" }
        }
      }
    }
  ]
}
```

## Credential binding

A manifest cannot choose or read a Vault entry. After installation, open Installed adapters, select the adapter, choose **Bind / change Vault credential**, and explicitly select the credential name you previously saved in Chromium Vault. The secret itself stays encrypted in Vault; the manifest stores only the selected credential's name. Never place API keys, passwords or tokens inside a manifest.

## Security and supported operations

- Manifest and action URLs must use HTTPS. Private/local IP hosts and redirects are blocked.
- Supported HTTP methods are GET, POST, PUT and DELETE.
- Mutating POST/PUT/DELETE actions require an in-app confirmation in foreground chats.
- Background research can invoke GET actions only.
- Credentials are sent only after the user binds a Vault entry to that adapter.
- Adapters are declarative; Chromium never downloads or executes APKs, DEX, scripts or arbitrary plugin code.
- Review third-party manifests and the destination service before installing or binding credentials.

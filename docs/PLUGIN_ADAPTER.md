# Chromium declarative adapter manifest

Plugins are **installable adapter descriptions**, not downloaded executable code. Chromium does not bundle provider-specific integrations. Search the web from the app for compatible adapter projects and manifests, review a provider's manifest, then paste its HTTPS manifest URL into Install.

Example manifest:

```json
{
  "id": "example_service",
  "name": "Example service",
  "version": "1.0.0",
  "description": "Example API adapter",
  "credentialKey": "example_service",
  "actions": [
    {
      "name": "list_items",
      "description": "List items from the connected account",
      "method": "GET",
      "url": "https://api.example.com/v1/items",
      "parameters": {
        "type": "object",
        "properties": {
          "limit": { "type": "integer", "description": "Maximum items" }
        }
      }
    }
  ]
}
```

The user stores the credential under the matching name in Chromium's Vault. The adapter receives it only when its action is invoked. Adapter manifests must use HTTPS; local/private network hosts and redirects are blocked. The runtime only supports declarative HTTPS GET/POST/PUT actions; it does not download or execute APK, DEX, scripts, or arbitrary plugin code. Review third-party manifests before installing them.

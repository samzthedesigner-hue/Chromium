package com.chromium.agent;
import java.net.*;
import java.io.*;
import org.json.*;
/** Fetches models exposed to the configured Groq API key; rate/quota limits remain provider-controlled. */
        public final class GroqModels {
    public static JSONArray list(String key)throws Exception {
        if (key == null || key.isEmpty())throw new Exception("Save a Groq key first");
        HttpURLConnection c = (HttpURLConnection)new URL("https://api.groq.com/openai/v1/models")
                .openConnection();
        try {
            c.setConnectTimeout(12000);
            c.setReadTimeout(20000);
            c.setRequestProperty("Authorization", "Bearer "+key);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            String body = Store.readStream(code<400 ? c.getInputStream():c.getErrorStream(), 1000000);
            if (code >= 400)throw new Exception("Groq HTTP "+code+": "+body);
            JSONArray source = new JSONObject(body).optJSONArray("data"), out = new JSONArray();
            if (source != null)for (int i = 0; i<source.length(); i++) {
                JSONObject m = source.getJSONObject(i);
                String id = m.optString("id");
                if (!id.toLowerCase().contains("compound"))out.put(new JSONObject().put("id", id)
                        .put("owned_by", m.optString("owned_by")));
            }
            return out;
        } finally {
            c.disconnect();
        }
    }
}

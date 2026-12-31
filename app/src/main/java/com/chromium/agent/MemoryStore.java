package com.chromium.agent;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
/** Durable assistant memory, independent of chat transcripts and Library files. */
        public class MemoryStore {
    private final Store store;
    public MemoryStore(Store store) {
        this.store = store;
    }
    private File data()throws Exception {
        return store.safe(store.memory, "facts.json");
    }
    public boolean enabled() {
        return store.context.getSharedPreferences("cfg", 0).getBoolean("memory_enabled", true);
    }
    public void setEnabled(boolean on) {
        store.context.getSharedPreferences("cfg", 0).edit().putBoolean("memory_enabled", on).apply();
    }
    /** Saves the new text first, so a rejected edit keeps the old fact. */
            public synchronized void update(String id, String text)throws Exception {
        if (text == null || text.trim().isEmpty())throw new Exception("Memory cannot be empty.");
        for (int i = 0, n = list().length(); i<n; i++) {
            JSONObject item = list().getJSONObject(i);
            if (item.optString("id").equals(id) && normalize(item.optString("fact")).equals(
                    normalize(text)))return;
        }
        boolean was = enabled();
        setEnabled(true);
        try {
            remember(text, "user");
            forget(id);
        } finally {
            setEnabled(was);
        }
    }
    public synchronized void remember(String fact, String source)throws Exception {
        if (fact == null || fact.trim().isEmpty())return;
        if (!enabled())throw new Exception("Memory is turned off.");
        String value = fact.trim();
        if (value.length()>1000)throw new Exception("Memory facts are limited to 1,000 characters.");
        if (value.matches("(?is).*-----BEGIN [A-Z ]*PRIVATE KEY-----.*") || value.matches((
                "(?is).*(?:api[_ -]?key|password|secret|access[_ -]?token)\\s" +
                "*[:=]\\s*[^\\s,;]+.*")) || value.matches("(?is).*(?:gsk_|sk-)[A-Za-z0-9_-]{20,}.*"))
                throw new Exception(("Secrets, passwords and API keys cannot be stored in persiste"
                + "nt memory."));
        File file = data();
        JSONArray old = file.exists() ? new JSONObject(Store.read(file)).optJSONArray("facts"):null;
        JSONArray facts = old == null ? new JSONArray():old;
        String key = normalize(value);
        for (int i = 0; i<facts.length(); i++) {
            JSONObject item = facts.getJSONObject(i);
            if (key.equals(normalize(item.optString("fact")))) {
                item.put("lastSeen", System.currentTimeMillis()).put("source", source == null ?
                        "user":source);
                Store.write(file, new JSONObject().put("version", 2).put("facts", facts).toString(),
                        false);
                return;
            }
        }
        facts.put(new JSONObject().put("id", UUID.randomUUID().toString()).put("fact", value)
                .put("source", source == null ? "user":source).put("created",
                System.currentTimeMillis())
                .put("lastSeen", System.currentTimeMillis()));
        Store.write(file, new JSONObject().put("version", 2).put("facts", facts).toString(), false);
    }
    public synchronized void forget(String id)throws Exception {
        JSONArray facts = list(), remaining = new JSONArray();
        for (int i = 0; i<facts.length(); i++)if (!facts.getJSONObject(i).optString("id").equals(id))
                remaining.put(facts.getJSONObject(i));
        Store.write(data(), new JSONObject().put("version", 2).put("facts", remaining).toString(),
                false);
    }
    public synchronized JSONArray list()throws Exception {
        File file = data();
        if (!file.exists())return new JSONArray();
        JSONArray facts = new JSONObject(Store.read(file)).optJSONArray("facts");
        return facts == null ? new JSONArray():facts;
    }
    /** Lexical relevance + recency ranking; no cloud embeddings or separate vector service. */
            public synchronized String recall(String query, int maxChars)throws Exception {
        if (!enabled())return "";
        JSONArray facts = list();
        Set<String> terms = tokens(query);
        ArrayList<JSONObject> ranked = new ArrayList<>();
        for (int i = 0; i<facts.length(); i++) {
            JSONObject item = facts.getJSONObject(i);
            String fact = item.optString("fact");
            Set<String> words = tokens(fact);
            int overlap = 0;
            for (String term:terms)if (words.contains(term))overlap++;
            long age = Math.max(0, System.currentTimeMillis()-item.optLong("lastSeen", item.optLong(
                    "created")));
            double recency = 1.0/(1.0+age/86400000.0);
            if (!terms.isEmpty() && overlap == 0)continue;
            double score = terms.isEmpty() ? recency:overlap*4.0+recency;
            item.put("_score", score);
            ranked.add(item);
        }
        Collections.sort(ranked, (a, b) -> Double.compare(b.optDouble("_score"), a.optDouble(
                "_score")));
        StringBuilder out = new StringBuilder();
        int included = 0;
        for (JSONObject item:ranked) {
            if (included >= 40)break;
            String fact = item.optString("fact");
            if (out.length()+fact.length()+3>maxChars)continue;
            out.append("- ").append(fact).append('\n');
            included++;
        }
        return out.toString();
    }
    /** Removes exact normalized duplicates while keeping the oldest stable memory id. */
            public synchronized int consolidate()throws Exception {
        JSONArray facts = list(), remaining = new JSONArray();
        HashSet<String> seen = new HashSet<>();
        int removed = 0;
        for (int i = 0; i<facts.length(); i++) {
            JSONObject item = facts.getJSONObject(i);
            String key = normalize(item.optString("fact"));
            if (key.isEmpty() || !seen.add(key)) {
                removed++;
                continue;
            }
            remaining.put(item);
        }
        if (removed>0)Store.write(data(), new JSONObject().put("version", 2).put("facts", remaining)
                .toString(), false);
        return removed;
    }
    public synchronized String context(int maxChars)throws Exception {
        if (!enabled())return "";
        JSONArray facts = list();
        StringBuilder out = new StringBuilder();
        for (int i = Math.max(0, facts.length()-40); i<facts.length(); i++) {
            String fact = facts.getJSONObject(i).optString("fact");
            if (out.length()+fact.length()+3>maxChars)continue;
            out.append("- ").append(fact).append('\n');
        }
        return out.toString();
    }
    private Set<String> tokens(String text) {
        HashSet<String> result = new HashSet<>();
        if (text == null)return result;
        for (String token:text.toLowerCase(Locale.US).split("[^a-z0-9]+"))
                if (token.length()>1 && !isStopWord(token))result.add(token);
        return result;
    }
    private boolean isStopWord(String word) {
        return (" the a an and or but if then else to of in on at by for from" +
                " with as is are was were be been being it this that these th" +
                "ose i me my we our you your he she they them their ").contains(" "+word+" ");
    }
    private String normalize(String text) {
        return text == null ? "":text.toLowerCase(Locale.US).replaceAll("[^a-z0-9]+", " ").trim()
                .replaceAll("\\s+", " ");
    }
}

package app.margin;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Talks to the AI provider you chose, with your own key, straight from the
 * device. No Margin server sits in between. Supported: Anthropic (Claude),
 * OpenAI, Google Gemini, OpenRouter, and any OpenAI-compatible server,
 * including one running on your own computer (Ollama, LM Studio).
 */
final class Ai {
    static final String CLAUDE = "claude", OPENAI = "openai", GEMINI = "gemini",
            OPENROUTER = "openrouter", CUSTOM = "custom";
    static final String[] PROVIDERS = {CLAUDE, OPENAI, GEMINI, OPENROUTER, CUSTOM};

    static final String SYSTEM = "You are Margin, a calm assistant built into an e-ink tablet "
            + "whose purpose is to help the person read more, write more, and stay focused and organised. "
            + "Your answers are shown on a black-and-white e-ink screen. Write plain text only: no markdown "
            + "headings, no tables, no bold or italics, no emoji. Use short paragraphs and simple '- ' bullets. "
            + "Be concise and concrete. Never pad. When you suggest tasks, write each as its own line starting "
            + "with '- '.";

    static final class AiException extends Exception {
        AiException(String m) { super(m); }
    }

    private Ai() {}

    static String name(String p) {
        switch (p) {
            case CLAUDE: return "Claude (Anthropic)";
            case OPENAI: return "OpenAI";
            case GEMINI: return "Google Gemini";
            case OPENROUTER: return "OpenRouter";
            default: return "Other / on my computer";
        }
    }

    static String keyUrl(String p) {
        switch (p) {
            case CLAUDE: return "https://console.anthropic.com/settings/keys";
            case OPENAI: return "https://platform.openai.com/api-keys";
            case GEMINI: return "https://aistudio.google.com/apikey";
            case OPENROUTER: return "https://openrouter.ai/keys";
            default: return "";
        }
    }

    /** A sensible starting model; "Load models" in settings lists what your key can use. */
    static String defaultModel(String p) {
        switch (p) {
            case CLAUDE: return "claude-opus-5-5";
            case OPENAI: return "gpt-6-luna";
            case GEMINI: return "gemini-flash-lite-latest";
            case OPENROUTER: return "anthropic/claude-opus-5-5";
            default: return "llama3.2";
        }
    }

    /** The chosen provider; before any choice, Gemini (free to start) unless a Claude key is already saved. */
    static String provider(Context c) {
        String p = Store.prefs(c).getString("aiProvider", null);
        if (p != null) return p;
        return Secret.has(c, "key_" + CLAUDE) ? CLAUDE : GEMINI;
    }

    static String model(Context c, String p) {
        String m = Store.prefs(c).getString("aiModel_" + p, "");
        return m.isEmpty() ? defaultModel(p) : m;
    }

    static String key(Context c, String p) { return Secret.get(c, "key_" + p); }

    static String baseUrl(Context c, String p) {
        switch (p) {
            case OPENAI: return "https://api.openai.com/v1";
            case OPENROUTER: return "https://openrouter.ai/api/v1";
            case CUSTOM: {
                String u = Store.prefs(c).getString("aiBaseUrl", "").trim();
                while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
                return u;
            }
            default: return "";
        }
    }

    /** Ready when the chosen provider has what it needs. */
    static boolean ready(Context c) {
        String p = provider(c);
        if (CUSTOM.equals(p)) return !baseUrl(c, p).isEmpty();
        return !key(c, p).isEmpty();
    }

    static String summary(Context c) {
        String p = provider(c);
        return name(p) + " · " + model(c, p);
    }

    // ---- requests -----------------------------------------------------------

    /** One reply for a conversation. messages: {role ("user"/"assistant"), text}. Blocking. */
    static String complete(Context c, String system, List<String[]> messages) throws AiException {
        String p = provider(c);
        String key = key(c, p), model = model(c, p);
        try {
            switch (p) {
                case CLAUDE: return claude(key, model, system, messages);
                case GEMINI: return gemini(key, model, system, messages);
                default: return openAi(baseUrl(c, p), key, model, system, messages, p);
            }
        } catch (JSONException e) {
            throw new AiException("The answer came back in a form Margin didn't expect.");
        } catch (IOException e) {
            throw new AiException("No connection to " + name(p) + ". Check Wi-Fi and try again.");
        }
    }

    private static String claude(String key, String model, String system, List<String[]> msgs)
            throws IOException, JSONException, AiException {
        JSONObject body = new JSONObject();
        body.put("model", model);
        body.put("max_tokens", 4096);
        body.put("system", system);
        body.put("messages", roles(msgs, "assistant", false, true));
        // Current Claude models may decline some requests; "default" fallbacks let the
        // API retry on a suitable model inside the same call instead of failing.
        boolean fallbacks = model.startsWith("claude-opus-5") || model.startsWith("claude-sonnet-5-5")
                || model.startsWith("claude-fable-5");
        if (fallbacks) body.put("fallbacks", "default");
        String[] h = fallbacks
                ? new String[]{"x-api-key", key, "anthropic-version", "2026-10-21",
                "anthropic-beta", "server-side-fallback-2026-07-01"}
                : new String[]{"x-api-key", key, "anthropic-version", "2026-10-21"};
        JSONObject r = post("https://api.anthropic.com/v1/messages", body, h);
        if ("refusal".equals(r.optString("stop_reason"))) {
            throw new AiException("The model declined this request.");
        }
        StringBuilder sb = new StringBuilder();
        JSONArray content = r.optJSONArray("content");
        if (content != null) {
            for (int i = 0; i < content.length(); i++) {
                JSONObject b = content.getJSONObject(i);
                if ("text".equals(b.optString("type"))) sb.append(b.optString("text"));
            }
        }
        if ("max_tokens".equals(r.optString("stop_reason"))) sb.append("\n\n(The answer was cut short.)");
        return sb.toString().trim();
    }

    private static String openAi(String base, String key, String model, String system,
                                 List<String[]> msgs, String p) throws IOException, JSONException, AiException {
        if (base.isEmpty()) throw new AiException("Add the server address in Margin settings → AI.");
        checkUrl(base);
        JSONObject body = new JSONObject();
        body.put("model", model);
        JSONArray m = new JSONArray();
        m.put(new JSONObject().put("role", "system").put("content", system));
        JSONArray rest = roles(msgs, "assistant", false);
        for (int i = 0; i < rest.length(); i++) m.put(rest.get(i));
        body.put("messages", m);
        List<String> h = new ArrayList<>();
        if (!key.isEmpty()) { h.add("Authorization"); h.add("Bearer " + key); }
        if (OPENROUTER.equals(p)) { h.add("X-Title"); h.add("Margin"); }
        JSONObject r = post(base + "/chat/completions", body, h.toArray(new String[0]));
        JSONArray ch = r.getJSONArray("choices");
        JSONObject first = ch.getJSONObject(0);
        String text = first.getJSONObject("message").optString("content", "");
        if ("length".equals(first.optString("finish_reason"))) text += "\n\n(The answer was cut short.)";
        return text.trim();
    }

    private static String gemini(String key, String model, String system, List<String[]> msgs)
            throws IOException, JSONException, AiException {
        JSONObject body = new JSONObject();
        body.put("systemInstruction", new JSONObject().put("parts",
                new JSONArray().put(new JSONObject().put("text", system))));
        body.put("contents", roles(msgs, "model", true));
        JSONObject r = post("https://generativelanguage.googleapis.com/v1beta/models/"
                + Uri.encode(model) + ":generateContent", body, new String[]{"x-goog-api-key", key});
        JSONArray cands = r.optJSONArray("candidates");
        if (cands == null || cands.length() == 0) {
            JSONObject fb = r.optJSONObject("promptFeedback");
            throw new AiException(fb != null ? "Gemini blocked this request (" + fb.optString("blockReason") + ")."
                    : "Gemini returned no answer.");
        }
        StringBuilder sb = new StringBuilder();
        JSONObject content = cands.getJSONObject(0).optJSONObject("content");
        JSONArray parts = content == null ? null : content.optJSONArray("parts");
        if (parts != null) {
            for (int i = 0; i < parts.length(); i++) {
                JSONObject part = parts.getJSONObject(i);
                if (!part.optBoolean("thought")) sb.append(part.optString("text"));
            }
        }
        return sb.toString().trim();
    }

    /** Converts the conversation to each provider's shape. */
    private static JSONArray roles(List<String[]> msgs, String assistantRole, boolean geminiShape)
            throws JSONException {
        return roles(msgs, assistantRole, geminiShape, false);
    }

    /**
     * A message may carry pictures: {role, text, jpegBase64, jpegBase64…}.
     * Each provider wants them in its own shape.
     */
    private static JSONArray roles(List<String[]> msgs, String assistantRole, boolean geminiShape, boolean claudeShape)
            throws JSONException {
        JSONArray a = new JSONArray();
        for (String[] m : msgs) {
            String role = "assistant".equals(m[0]) ? assistantRole : "user";
            JSONObject o = new JSONObject().put("role", role);
            boolean pics = m.length > 2;
            if (geminiShape) {
                JSONArray parts = new JSONArray();
                for (int i = 2; i < m.length; i++) {
                    parts.put(new JSONObject().put("inline_data",
                            new JSONObject().put("mime_type", "image/jpeg").put("data", m[i])));
                }
                parts.put(new JSONObject().put("text", m[1]));
                o.put("parts", parts);
            } else if (!pics) {
                o.put("content", m[1]);
            } else if (claudeShape) {
                JSONArray content = new JSONArray();
                for (int i = 2; i < m.length; i++) {
                    content.put(new JSONObject().put("type", "image").put("source", new JSONObject()
                            .put("type", "base64").put("media_type", "image/jpeg").put("data", m[i])));
                }
                content.put(new JSONObject().put("type", "text").put("text", m[1]));
                o.put("content", content);
            } else {
                JSONArray content = new JSONArray();
                content.put(new JSONObject().put("type", "text").put("text", m[1]));
                for (int i = 2; i < m.length; i++) {
                    content.put(new JSONObject().put("type", "image_url").put("image_url",
                            new JSONObject().put("url", "data:image/jpeg;base64," + m[i])));
                }
                o.put("content", content);
            }
            a.put(o);
        }
        return a;
    }

    /** Lists the model names your key can use, for the picker in settings. Blocking. */
    static List<String> models(Context c, String p) throws AiException {
        String key = key(c, p);
        List<String> out = new ArrayList<>();
        try {
            if (CLAUDE.equals(p)) {
                JSONObject r = get("https://api.anthropic.com/v1/models?limit=100",
                        new String[]{"x-api-key", key, "anthropic-version", "2026-10-21"});
                JSONArray d = r.optJSONArray("data");
                for (int i = 0; d != null && i < d.length(); i++) out.add(d.getJSONObject(i).optString("id"));
                return out; // already newest first
            } else if (GEMINI.equals(p)) {
                JSONObject r = get("https://generativelanguage.googleapis.com/v1beta/models?pageSize=200",
                        new String[]{"x-goog-api-key", key});
                JSONArray d = r.optJSONArray("models");
                for (int i = 0; d != null && i < d.length(); i++) {
                    JSONObject m = d.getJSONObject(i);
                    JSONArray methods = m.optJSONArray("supportedGenerationMethods");
                    if (methods != null && !methods.toString().contains("generateContent")) continue;
                    out.add(m.optString("name").replaceFirst("^models/", ""));
                }
            } else {
                String base = baseUrl(c, p);
                if (base.isEmpty()) throw new AiException("Add the server address first.");
                checkUrl(base);
                JSONObject r = get(base + "/models", key.isEmpty() ? new String[0]
                        : new String[]{"Authorization", "Bearer " + key});
                JSONArray d = r.optJSONArray("data");
                for (int i = 0; d != null && i < d.length(); i++) out.add(d.getJSONObject(i).optString("id"));
            }
        } catch (JSONException e) {
            throw new AiException("The model list came back in a form Margin didn't expect.");
        } catch (IOException e) {
            throw new AiException("No connection to " + name(p) + ".");
        }
        Collections.sort(out);
        return out;
    }

    // ---- http ---------------------------------------------------------------

    /** Plain http is only for servers on your own network; everything else must be https. */
    static void checkUrl(String url) throws AiException {
        Uri u = Uri.parse(url);
        String scheme = u.getScheme() == null ? "" : u.getScheme();
        if ("https".equals(scheme)) return;
        if (!"http".equals(scheme)) throw new AiException("The address must start with https://");
        String host = u.getHost() == null ? "" : u.getHost();
        boolean local = host.equals("localhost") || host.endsWith(".local") || host.endsWith(".lan")
                || host.endsWith(".home.arpa");
        if (!local) {
            try {
                InetAddress a = InetAddress.getByName(host);
                local = a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress();
            } catch (IOException ignored) {}
        }
        if (!local) throw new AiException("Use https:// for servers outside your home network.");
    }

    private static JSONObject post(String url, JSONObject body, String[] headers)
            throws IOException, JSONException, AiException {
        return request("POST", url, body, headers);
    }

    private static JSONObject get(String url, String[] headers)
            throws IOException, JSONException, AiException {
        return request("GET", url, null, headers);
    }

    private static JSONObject request(String method, String url, JSONObject body, String[] headers)
            throws IOException, JSONException, AiException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        try {
            h.setRequestMethod(method);
            h.setConnectTimeout(20_000);
            h.setReadTimeout(180_000);
            h.setRequestProperty("Accept", "application/json");
            for (int i = 0; i + 1 < headers.length; i += 2) h.setRequestProperty(headers[i], headers[i + 1]);
            if (body != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/json");
                byte[] b = body.toString().getBytes(StandardCharsets.UTF_8);
                h.setFixedLengthStreamingMode(b.length);
                try (OutputStream o = h.getOutputStream()) { o.write(b); }
            }
            int code = h.getResponseCode();
            InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
            String text = in == null ? "" : readAll(in);
            if (code >= 400) throw new AiException(explain(code, text));
            return new JSONObject(text);
        } finally {
            h.disconnect();
        }
    }

    /** Turns provider errors into one short sentence. */
    static String explain(int code, String text) {
        String msg = "";
        try {
            Object e = new JSONObject(text).opt("error");
            if (e instanceof JSONObject) msg = ((JSONObject) e).optString("message");
            else if (e instanceof String) msg = (String) e;
            if (e instanceof JSONArray && ((JSONArray) e).length() > 0) {
                msg = ((JSONArray) e).optJSONObject(0).optString("message");
            }
        } catch (JSONException ignored) {}
        String head;
        switch (code) {
            case 400: head = "The provider rejected the request"; break;
            case 401: case 403: head = "The key wasn't accepted"; break;
            case 404: head = "That model wasn't found"; break;
            case 429: head = "Too many requests or out of credit"; break;
            default: head = code >= 500 ? "The provider is having trouble" : "Error " + code;
        }
        if (msg.length() > 220) msg = msg.substring(0, 220) + "…";
        return msg.isEmpty() ? head + "." : head + ": " + msg;
    }

    private static String readAll(InputStream in) throws IOException {
        try (InputStream s = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        }
    }

    /** Removes markdown the model may still send, so e-ink shows clean text. */
    static String clean(String s) {
        if (s == null) return "";
        String[] lines = s.replace("\r", "").split("\n", -1);
        StringBuilder sb = new StringBuilder();
        for (String l : lines) {
            String t = l;
            t = t.replaceFirst("^\\s{0,3}#{1,6}\\s+", "");
            t = t.replaceFirst("^(\\s*)[*•]\\s+", "$1- ");
            t = t.replaceAll("\\*\\*(.+?)\\*\\*", "$1").replaceAll("__(.+?)__", "$1");
            t = t.replaceAll("(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])", "$1");
            t = t.replaceAll("`([^`]+)`", "$1");
            if (t.trim().equals("```")) continue;
            sb.append(t).append('\n');
        }
        return sb.toString().trim();
    }

    /** Pulls "- task" lines out of an answer. */
    static List<String> bullets(String s) {
        List<String> out = new ArrayList<>();
        for (String l : s.split("\n")) {
            String t = l.trim();
            if (t.startsWith("- [ ] ")) t = t.substring(6);
            else if (t.startsWith("- ")) t = t.substring(2);
            else if (t.matches("^\\d+[.)]\\s+.*")) t = t.replaceFirst("^\\d+[.)]\\s+", "");
            else continue;
            t = t.trim();
            if (!t.isEmpty() && t.length() < 200) out.add(t);
        }
        return out;
    }

}

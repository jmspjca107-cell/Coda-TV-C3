package com.coda.tv;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of Coda's TTMLLyricParser.swift + TimedLyricParser.swift:
 * Supports AMLL TTML syllable lyrics, NetEase YRC word-synced lyrics,
 * and classic LRC + bilingual translations.
 */
final class LyricEngine {
    private static final Pattern LRC_TIME = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern LRC_OFFSET = Pattern.compile("^\\[offset:\\s*([+-]?\\d+)\\s*\\]$", Pattern.CASE_INSENSITIVE);
    private static final Pattern YRC_LINE = Pattern.compile("^\\[(\\d+),(\\d+)\\](.*)$");
    private static final Pattern YRC_WORD = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)");

    /**
     * Parses native Qishui Music word-by-word synced lyrics from audioWithLyricsOption.lyrics.sentences[].
     */
    static Models.LyricBundle parseQishuiLyrics(JSONObject lyricsObj) {
        if (lyricsObj == null) return new Models.LyricBundle(Collections.emptyList(), "");
        JSONArray sentences = lyricsObj.optJSONArray("sentences");
        if (sentences == null || sentences.length() == 0) {
            return new Models.LyricBundle(Collections.emptyList(), "");
        }
        List<Models.LyricLine> lines = new ArrayList<>();
        boolean hasWords = false;
        for (int i = 0; i < sentences.length(); i++) {
            JSONObject s = sentences.optJSONObject(i);
            if (s == null) continue;
            long startMs = s.optLong("startMs", -1L);
            long endMs = s.optLong("endMs", -1L);
            if (startMs < 0L) continue;
            String text = s.optString("text", "").trim();
            List<Models.LyricSyllable> syls = new ArrayList<>();
            JSONArray words = s.optJSONArray("words");
            if (words != null && words.length() > 1) {
                StringBuilder joined = new StringBuilder();
                for (int w = 0; w < words.length(); w++) {
                    JSONObject wo = words.optJSONObject(w);
                    if (wo == null) continue;
                    String wt = wo.optString("text", "");
                    if (wt.isEmpty()) continue;
                    long ws = wo.optLong("startMs", startMs);
                    long we = wo.optLong("endMs", Math.max(ws + 40L, endMs));
                    syls.add(new Models.LyricSyllable(wt, ws, Math.max(ws + 30L, we)));
                    joined.append(wt);
                }
                if (text.isEmpty()) text = joined.toString().trim();
                if (!syls.isEmpty()) hasWords = true;
            }
            if (text.isEmpty() || isNoiseMetadataLine(text)) continue;
            String trans = s.optString("translation", "").trim();
            long durMs = endMs > startMs ? (endMs - startMs) : 3500L;
            lines.add(new Models.LyricLine(startMs, Math.max(300L, durMs), text, trans, "", syls));
        }
        Collections.sort(lines, Comparator.comparingLong(a -> a.timeMs));
        String label = hasWords ? "汽水官方 · 逐字歌词" : "汽水官方歌词";
        return new Models.LyricBundle(lines, label);
    }

    static Models.LyricBundle parseTtml(String xml, String sourceLabel) {
        if (xml == null || !xml.contains("<tt")) return new Models.LyricBundle(Collections.emptyList(), sourceLabel);
        List<Models.LyricLine> lines = new ArrayList<>();
        Map<String, String> headTranslations = new HashMap<>();
        Map<String, String> headRomans = new HashMap<>();

        try {
            XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            XmlPullParser p = factory.newPullParser();
            p.setInput(new StringReader(xml));

            String auxSection = null;
            String currentAuxFor = null;
            StringBuilder auxBuf = new StringBuilder();

            boolean inP = false;
            long pBegin = 0;
            long pEnd = 0;
            String pKey = "";
            StringBuilder pFallbackText = new StringBuilder();
            List<Models.LyricSyllable> pSyllables = new ArrayList<>();
            StringBuilder pTrans = new StringBuilder();
            StringBuilder pRoman = new StringBuilder();

            int spanDepth = 0;
            String currentSpanRole = null;
            long spanBegin = -1;
            long spanEnd = -1;
            StringBuilder spanText = new StringBuilder();

            int event = p.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String tag = localName(p.getName());
                    if ("translation".equals(tag)) {
                        auxSection = "translation";
                    } else if ("transliteration".equals(tag)) {
                        auxSection = "transliteration";
                    } else if (auxSection != null && "text".equals(tag)) {
                        currentAuxFor = attr(p, "for");
                        auxBuf.setLength(0);
                    } else if ("p".equals(tag)) {
                        long b = parseTtmlTime(attr(p, "begin"));
                        long e = parseTtmlTime(attr(p, "end"));
                        if (b >= 0 && e >= b) {
                            inP = true;
                            pBegin = b;
                            pEnd = e;
                            pKey = attr(p, "key");
                            pFallbackText.setLength(0);
                            pSyllables = new ArrayList<>();
                            pTrans.setLength(0);
                            pRoman.setLength(0);
                            spanDepth = 0;
                            currentSpanRole = null;
                        }
                    } else if (inP && "span".equals(tag)) {
                        spanDepth++;
                        String role = attr(p, "role");
                        if (spanDepth == 1) {
                            currentSpanRole = role;
                            spanBegin = parseTtmlTime(attr(p, "begin"));
                            spanEnd = parseTtmlTime(attr(p, "end"));
                            spanText.setLength(0);
                        }
                    }
                } else if (event == XmlPullParser.TEXT) {
                    String txt = p.getText();
                    if (txt != null) {
                        if (currentAuxFor != null) {
                            auxBuf.append(txt);
                        } else if (inP) {
                            if (spanDepth >= 1) {
                                spanText.append(txt);
                            } else {
                                pFallbackText.append(txt);
                            }
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    String tag = localName(p.getName());
                    if ("translation".equals(tag) || "transliteration".equals(tag)) {
                        auxSection = null;
                    } else if (currentAuxFor != null && "text".equals(tag)) {
                        String val = auxBuf.toString().trim();
                        if (!val.isEmpty()) {
                            if ("translation".equals(auxSection) && !headTranslations.containsKey(currentAuxFor)) {
                                headTranslations.put(currentAuxFor, val);
                            } else if ("transliteration".equals(auxSection) && !headRomans.containsKey(currentAuxFor)) {
                                headRomans.put(currentAuxFor, val);
                            }
                        }
                        currentAuxFor = null;
                    } else if (inP && "span".equals(tag)) {
                        if (spanDepth == 1) {
                            String txt = spanText.toString();
                            if ("x-translation".equals(currentSpanRole)) {
                                pTrans.append(txt);
                            } else if ("x-roman".equals(currentSpanRole)) {
                                pRoman.append(txt);
                            } else if (!"x-bg".equals(currentSpanRole)) {
                                if (spanBegin >= 0 && spanEnd >= spanBegin && !txt.isEmpty()) {
                                    pSyllables.add(new Models.LyricSyllable(txt, spanBegin, spanEnd));
                                } else {
                                    pFallbackText.append(txt);
                                }
                            }
                            currentSpanRole = null;
                            spanBegin = -1;
                            spanEnd = -1;
                        }
                        spanDepth = Math.max(0, spanDepth - 1);
                    } else if (inP && "p".equals(tag)) {
                        inP = false;
                        String text;
                        if (!pSyllables.isEmpty()) {
                            StringBuilder joined = new StringBuilder();
                            for (Models.LyricSyllable s : pSyllables) joined.append(s.text);
                            text = joined.toString().trim();
                        } else {
                            text = pFallbackText.toString().trim();
                        }
                        if (!text.isEmpty() && !isNoiseMetadataLine(text)) {
                            String trans = pTrans.toString().trim();
                            if (trans.isEmpty() && pKey != null && headTranslations.containsKey(pKey)) {
                                trans = headTranslations.get(pKey);
                            }
                            String roma = pRoman.toString().trim();
                            if (roma.isEmpty() && pKey != null && headRomans.containsKey(pKey)) {
                                roma = headRomans.get(pKey);
                            }
                            lines.add(new Models.LyricLine(
                                pBegin,
                                Math.max(300, pEnd - pBegin),
                                text,
                                trans,
                                roma,
                                pSyllables
                            ));
                        }
                    }
                }
                event = p.next();
            }
        } catch (Throwable ignored) {
        }

        Collections.sort(lines, Comparator.comparingLong(a -> a.timeMs));
        return new Models.LyricBundle(lines, sourceLabel);
    }

    static Models.LyricBundle parseNetease(String yrc, String lrc, String tlyric, String romalrc, String sourceLabel) {
        List<Models.LyricLine> yrcLines = parseYrc(yrc);
        List<Models.LyricLine> lrcLines = parseLrc(lrc);
        boolean usedYrc = !yrcLines.isEmpty();
        List<Models.LyricLine> primary = usedYrc ? yrcLines : lrcLines;

        if (!primary.isEmpty()) {
            List<Models.LyricLine> transLines = parseLrc(tlyric);
            if (!transLines.isEmpty()) {
                attachSecondary(primary, transLines, true);
            }
            List<Models.LyricLine> romaLines = parseLrc(romalrc);
            if (!romaLines.isEmpty()) {
                attachSecondary(primary, romaLines, false);
            }
        }
        String label = usedYrc ? sourceLabel + " · 逐字 YRC" : sourceLabel;
        return new Models.LyricBundle(primary, label);
    }

    static List<Models.LyricLine> parseYrc(String source) {
        List<Models.LyricLine> out = new ArrayList<>();
        if (source == null || source.isEmpty()) return out;
        String[] rawLines = source.split("\\r?\\n");
        for (String raw : rawLines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("{")) {
                // Skip NetEase JSON metadata credits to keep lyrics clean like Coda
                continue;
            }
            Matcher lm = YRC_LINE.matcher(line);
            if (!lm.matches()) continue;
            long lineStart = parseLongSafe(lm.group(1));
            long lineDur = parseLongSafe(lm.group(2));
            String body = lm.group(3);
            if (body == null || body.trim().isEmpty()) continue;

            List<Models.LyricSyllable> syllables = new ArrayList<>();
            Matcher wm = YRC_WORD.matcher(body);
            List<int[]> spans = new ArrayList<>();
            List<long[]> timings = new ArrayList<>();
            while (wm.find()) {
                spans.add(new int[]{wm.start(), wm.end()});
                timings.add(new long[]{parseLongSafe(wm.group(1)), parseLongSafe(wm.group(2))});
            }
            StringBuilder fullText = new StringBuilder();
            for (int i = 0; i < spans.size(); i++) {
                int textStart = spans.get(i)[1];
                int textEnd = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : body.length();
                if (textEnd <= textStart) continue;
                String piece = body.substring(textStart, textEnd);
                if (piece.isEmpty()) continue;
                long sStart = timings.get(i)[0];
                long sDur = timings.get(i)[1];
                syllables.add(new Models.LyricSyllable(piece, sStart, sStart + Math.max(40, sDur)));
                fullText.append(piece);
            }
            String text = fullText.toString().trim();
            if (text.isEmpty() || isNoiseMetadataLine(text)) continue;
            out.add(new Models.LyricLine(lineStart, Math.max(400, lineDur), text, "", "", syllables));
        }
        Collections.sort(out, Comparator.comparingLong(a -> a.timeMs));
        return out;
    }

    static List<Models.LyricLine> parseLrc(String source) {
        List<Models.LyricLine> out = new ArrayList<>();
        if (source == null || source.isEmpty()) return out;
        long offsetMs = 0L;
        String[] rawLines = source.split("\\r?\\n");
        for (String raw : rawLines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("{")) {
                // Parse optional JSON line text only if meaningful; skip credits
                continue;
            }
            Matcher om = LRC_OFFSET.matcher(line);
            if (om.matches()) {
                offsetMs = parseLongSafe(om.group(1));
                continue;
            }
            Matcher m = LRC_TIME.matcher(line);
            List<Long> timestamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = parseLongSafe(m.group(1));
                long sec = parseLongSafe(m.group(2));
                String frac = m.group(3);
                long ms = 0;
                if (frac != null && !frac.isEmpty()) {
                    if (frac.length() == 1) ms = parseLongSafe(frac) * 100;
                    else if (frac.length() == 2) ms = parseLongSafe(frac) * 10;
                    else ms = parseLongSafe(frac.substring(0, 3));
                }
                long adjusted = Math.max(0L, (min * 60_000L + sec * 1000L + ms) - offsetMs);
                timestamps.add(adjusted);
                lastEnd = m.end();
            }
            if (timestamps.isEmpty()) continue;
            String text = line.substring(lastEnd).trim();
            if (text.isEmpty() || isNoiseMetadataLine(text)) continue;
            for (long ts : timestamps) {
                out.add(new Models.LyricLine(ts, 0, text, "", "", null));
            }
        }
        Collections.sort(out, Comparator.comparingLong(a -> a.timeMs));
        // Infer durations
        List<Models.LyricLine> withDurations = new ArrayList<>(out.size());
        for (int i = 0; i < out.size(); i++) {
            Models.LyricLine cur = out.get(i);
            long dur = (i + 1 < out.size())
                ? Math.max(600, out.get(i + 1).timeMs - cur.timeMs)
                : 4500L;
            withDurations.add(new Models.LyricLine(cur.timeMs, dur, cur.text, cur.translation, cur.romanization, cur.syllables));
        }
        return withDurations;
    }

    private static void attachSecondary(List<Models.LyricLine> target, List<Models.LyricLine> secondary, boolean isTranslation) {
        for (Models.LyricLine line : target) {
            Models.LyricLine best = null;
            long bestDiff = 650L;
            for (Models.LyricLine sec : secondary) {
                long diff = Math.abs(sec.timeMs - line.timeMs);
                if (diff <= bestDiff) {
                    bestDiff = diff;
                    best = sec;
                }
            }
            if (best != null && !best.text.equalsIgnoreCase(line.text)) {
                if (isTranslation) line.translation = best.text;
                else line.romanization = best.text;
            }
        }
    }

    static int findActiveIndex(List<Models.LyricLine> lines, long positionMs) {
        if (lines == null || lines.isEmpty()) return -1;
        int lo = 0;
        int hi = lines.size() - 1;
        int best = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (lines.get(mid).timeMs <= positionMs + 80L) {
                best = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return best;
    }

    /**
     * Lightweight fallback chorus detector from repeated lyric stanzas when official chorus APIs
     * return no metadata (e.g. indie or local FLAC files). Finds the earliest repeated refrain
     * starting in the 18%-62% window of the track.
     */
    static Models.ChorusInfo detectChorusFromLyrics(List<Models.LyricLine> lines, long durationMs) {
        if (lines == null || lines.size() < 8) return null;
        long total = durationMs > 0 ? durationMs : (lines.get(lines.size() - 1).timeMs + 5000L);
        if (total < 45_000L) return null;
        long minStart = Math.round(total * 0.18);
        long maxStart = Math.round(total * 0.62);

        String[] norms = new String[lines.size()];
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).text == null ? "" : lines.get(i).text;
            norms[i] = t.toLowerCase(java.util.Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        }
        for (int i = 0; i < lines.size() - 3; i++) {
            long ts = lines.get(i).timeMs;
            if (ts < minStart || ts > maxStart) continue;
            if (norms[i].length() < 4) continue;
            for (int j = i + 4; j < lines.size() - 1; j++) {
                if (lines.get(j).timeMs - ts < 18_000L) continue;
                if (norms[i].equals(norms[j])) {
                    boolean nextMatches = (i + 1 < lines.size() && j + 1 < lines.size()
                        && norms[i + 1].length() >= 4 && norms[i + 1].equals(norms[j + 1]));
                    if (nextMatches || norms[i].length() >= 8) {
                        long endMs = Math.min(total - 2_000L, ts + 32_000L);
                        return new Models.ChorusInfo(ts, endMs, "智能识别高潮");
                    }
                }
            }
        }
        return null;
    }

    private static boolean isNoiseMetadataLine(String text) {
        String s = text.trim();
        if (s.isEmpty() || s.equals("//")) return true;
        if (s.contains(":") || s.contains("：")) {
            String head = s.split("[:：]", 2)[0].trim();
            String[] prefixes = {
                "作词", "作曲", "编曲", "制作", "混音", "母带", "录音", "和声", "和音",
                "吉他", "贝斯", "钢琴", "弦乐", "监制", "统筹", "企划", "发行", "出品",
                "联合出品", "词版权", "曲版权", "版权", "录音作品", "演唱", "人声", "音频",
                "配唱", "乐器", "词", "曲", "OP", "SP", "Produced", "Written", "Lyrics", "Music"
            };
            for (String p : prefixes) {
                if (head.equalsIgnoreCase(p) || head.startsWith(p)) return true;
            }
            if (head.contains("版权") || head.contains("出品") || head.contains("制作") || head.contains("录音") || head.contains("混音")) {
                return true;
            }
        }
        return false;
    }

    private static long parseTtmlTime(String raw) {
        if (raw == null) return -1;
        String s = raw.trim();
        if (s.isEmpty()) return -1;
        try {
            if (s.endsWith("ms")) {
                return Math.round(Double.parseDouble(s.substring(0, s.length() - 2)));
            }
            if (s.endsWith("s")) {
                return Math.round(Double.parseDouble(s.substring(0, s.length() - 1)) * 1000.0);
            }
            String[] parts = s.split(":");
            if (parts.length == 3) {
                double h = Double.parseDouble(parts[0]);
                double m = Double.parseDouble(parts[1]);
                double sec = Double.parseDouble(parts[2]);
                return Math.round((h * 3600.0 + m * 60.0 + sec) * 1000.0);
            } else if (parts.length == 2) {
                double m = Double.parseDouble(parts[0]);
                double sec = Double.parseDouble(parts[1]);
                return Math.round((m * 60.0 + sec) * 1000.0);
            } else {
                return Math.round(Double.parseDouble(s) * 1000.0);
            }
        } catch (Exception ignored) {
            return -1;
        }
    }

    private static String localName(String tag) {
        if (tag == null) return "";
        int idx = tag.indexOf(':');
        return idx >= 0 ? tag.substring(idx + 1) : tag;
    }

    private static String attr(XmlPullParser p, String wantedLocal) {
        int count = p.getAttributeCount();
        for (int i = 0; i < count; i++) {
            String name = localName(p.getAttributeName(i));
            if (wantedLocal.equals(name)) {
                String v = p.getAttributeValue(i);
                return v == null ? "" : v;
            }
        }
        return "";
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ignored) {
            return 0;
        }
    }
}

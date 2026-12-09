import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds Meeple Keeper's BGG lists from BoardGameGeek's rankings file.
 *
 *   java tools/BuildRankings.java <boardgames_ranks.csv> <out-dir> [file-date]
 *
 * Writes <out-dir>/rankings.json: the top 100 base games of all time and the top 10 of every year from 1970 on,
 * each with BGG's rank, name, year, geek rating and small cover link. Only these small lists are published,
 * never the rankings file itself.
 *
 * Covers come from BGG's XML API (thing, 20 ids a call, 5 s apart, as BGG asks), using the token in the
 * BGG_TOKEN environment variable. Without it the lists are written without covers.
 *
 * The rankings file is downloaded by hand from https://boardgamegeek.com/data_dumps/bg_ranks while signed in
 * (BGG doesn't accept the app token for it yet; asked Dec 2026).
 */
public class BuildRankings {
    static final int TOP = 100, PER_YEAR = 10, FIRST_YEAR = 1970;

    record Game(int id, String name, int year, int rank, double rating) {}

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.err.println("usage: java tools/BuildRankings.java <boardgames_ranks.csv> <out-dir> [file-date]");
            System.exit(2);
        }
        List<Game> ranked = read(Path.of(args[0]));
        String fileDate = args.length > 2 ? args[2] : LocalDate.now().toString();
        int thisYear = LocalDate.now().getYear();

        List<Game> top = ranked.subList(0, Math.min(TOP, ranked.size()));
        Map<Integer, List<Game>> byYear = new TreeMap<>();
        for (Game g : ranked) {
            if (g.year < FIRST_YEAR || g.year > thisYear) continue;
            List<Game> list = byYear.computeIfAbsent(g.year, y -> new ArrayList<>());
            if (list.size() < PER_YEAR) list.add(g);
        }

        List<Integer> ids = new ArrayList<>();
        for (Game g : top) ids.add(g.id);
        for (List<Game> l : byYear.values()) for (Game g : l) if (!ids.contains(g.id)) ids.add(g.id);
        Map<Integer, String> thumbs = thumbnails(ids, System.getenv("BGG_TOKEN"));

        StringBuilder out = new StringBuilder();
        out.append("{\n  \"format\": 1,\n  \"rankingsDate\": \"").append(fileDate).append("\",\n");
        out.append("  \"builtAt\": \"").append(LocalDate.now()).append("\",\n");
        out.append("  \"top100\": [\n");
        appendGames(out, top, thumbs, "    ");
        out.append("  ],\n  \"byYear\": {\n");
        int n = 0;
        for (Map.Entry<Integer, List<Game>> e : ((TreeMap<Integer, List<Game>>) byYear).descendingMap().entrySet()) {
            out.append("    \"").append(e.getKey()).append("\": [\n");
            appendGames(out, e.getValue(), thumbs, "      ");
            out.append("    ]").append(++n < byYear.size() ? "," : "").append("\n");
        }
        out.append("  }\n}\n");
        Path dir = Path.of(args[1]);
        Files.createDirectories(dir);
        Path tmp = dir.resolve("rankings.json.tmp");
        Files.writeString(tmp, out.toString(), StandardCharsets.UTF_8);
        Files.move(tmp, dir.resolve("rankings.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        System.out.printf("%d ranked base games; top %d; %d years; %d of %d covers%n",
            ranked.size(), top.size(), byYear.size(), thumbs.size(), ids.size());
    }

    static void appendGames(StringBuilder out, List<Game> games, Map<Integer, String> thumbs, String indent) {
        for (int i = 0; i < games.size(); i++) {
            Game g = games.get(i);
            out.append(indent).append(String.format(java.util.Locale.US,
                "{\"rank\": %d, \"id\": %d, \"name\": \"%s\", \"year\": \"%d\", \"rating\": %.3f, \"thumbnail\": \"%s\"}",
                g.rank, g.id, json(g.name), g.year, g.rating, json(thumbs.getOrDefault(g.id, ""))));
            out.append(i < games.size() - 1 ? ",\n" : "\n");
        }
    }

    /** Ranked base games (no expansions), best first. */
    static List<Game> read(Path csv) throws IOException {
        List<String> lines = Files.readAllLines(csv, StandardCharsets.UTF_8);
        List<String> header = parse(lines.get(0));
        int id = header.indexOf("id"), name = header.indexOf("name"), year = header.indexOf("yearpublished"),
            rank = header.indexOf("rank"), bayes = header.indexOf("bayesaverage"), exp = header.indexOf("is_expansion");
        if (Math.min(Math.min(id, name), Math.min(rank, exp)) < 0) throw new IOException("Unexpected columns: " + header);
        List<Game> games = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            List<String> f = parse(lines.get(i));
            if (f.size() < header.size()) continue;
            int r = toInt(f.get(rank));
            if (r <= 0 || "1".equals(f.get(exp))) continue;
            games.add(new Game(toInt(f.get(id)), f.get(name), toInt(f.get(year)), r, toDouble(f.get(bayes))));
        }
        games.sort((a, b) -> Integer.compare(a.rank, b.rank));
        return games;
    }

    /** One CSV line: commas separate, quotes wrap fields, "" is a quote inside one. */
    static List<String> parse(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (c == '"') quoted = false;
                else cur.append(c);
            } else if (c == '"') quoted = true;
            else if (c == ',') { out.add(cur.toString()); cur.setLength(0); }
            else cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }

    /** Small cover links for [ids] from BGG's thing API, 20 at a time, 5 s apart; empty without a token. */
    static Map<Integer, String> thumbnails(List<Integer> ids, String token) throws InterruptedException {
        Map<Integer, String> out = new HashMap<>();
        if (token == null || token.isBlank()) {
            System.err.println("No BGG_TOKEN: lists written without covers.");
            return out;
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
        Pattern item = Pattern.compile("<item type=\"[^\"]+\" id=\"(\\d+)\">(.*?)</item>", Pattern.DOTALL);
        Pattern thumb = Pattern.compile("<thumbnail>\\s*([^<]*?)\\s*</thumbnail>");
        for (int i = 0; i < ids.size(); i += 20) {
            List<Integer> chunk = ids.subList(i, Math.min(i + 20, ids.size()));
            String url = "https://boardgamegeek.com/xmlapi2/thing?id=" + String.join(",", chunk.stream().map(String::valueOf).toList());
            for (int attempt = 1; attempt <= 4; attempt++) {
                try {
                    HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(url))
                        .header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(60)).build(),
                        HttpResponse.BodyHandlers.ofString());
                    if (r.statusCode() == 200) {
                        Matcher m = item.matcher(r.body());
                        while (m.find()) {
                            Matcher t = thumb.matcher(m.group(2));
                            if (t.find() && t.group(1).startsWith("https://")) out.put(Integer.parseInt(m.group(1)), t.group(1));
                        }
                        break;
                    }
                    System.err.println("BGG answered " + r.statusCode() + "; waiting");
                } catch (IOException e) {
                    System.err.println("BGG request failed (" + e.getMessage() + "); waiting");
                }
                Thread.sleep(5_000L * attempt * 2);
            }
            Thread.sleep(5_000);
        }
        return out;
    }

    static String json(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> { if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c); }
            }
        }
        return b.toString();
    }

    static int toInt(String s) { try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return 0; } }
    static double toDouble(String s) { try { return Double.parseDouble(s.trim()); } catch (NumberFormatException e) { return 0; } }
}

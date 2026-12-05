package app.morphe.extension.newx.pornfilter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Compact Aho-Corasick automaton over UTF-16 chars; built once, searched many times, thread-safe. */
final class AhoCorasick {
    interface Sink {
        void hit(int patternIndex, int start, int endExclusive);
    }

    private final int[][] keys;
    private final int[][] next;
    private final int[] fail;
    private final int[] dictLink;
    private final int[][] outputs;
    private final int[] patternLength;

    private AhoCorasick(int[][] keys, int[][] next, int[] fail, int[] dictLink, int[][] outputs, int[] patternLength) {
        this.keys = keys;
        this.next = next;
        this.fail = fail;
        this.dictLink = dictLink;
        this.outputs = outputs;
        this.patternLength = patternLength;
    }

    static AhoCorasick build(List<String> patterns) {
        List<Map<Character, Integer>> trie = new ArrayList<>();
        List<List<Integer>> out = new ArrayList<>();
        trie.add(new HashMap<>());
        out.add(null);
        int[] lengths = new int[patterns.size()];
        for (int p = 0; p < patterns.size(); p++) {
            String pat = patterns.get(p);
            lengths[p] = pat.length();
            if (pat.isEmpty()) continue;
            int node = 0;
            for (int i = 0; i < pat.length(); i++) {
                char c = pat.charAt(i);
                Integer child = trie.get(node).get(c);
                if (child == null) {
                    child = trie.size();
                    trie.add(new HashMap<>());
                    out.add(null);
                    trie.get(node).put(c, child);
                }
                node = child;
            }
            if (out.get(node) == null) out.set(node, new ArrayList<>(1));
            out.get(node).add(p);
        }
        int n = trie.size();
        int[][] keys = new int[n][];
        int[][] next = new int[n][];
        for (int i = 0; i < n; i++) {
            Map<Character, Integer> m = trie.get(i);
            int[] ks = new int[m.size()];
            int idx = 0;
            for (Character c : m.keySet()) ks[idx++] = c;
            Arrays.sort(ks);
            int[] ts = new int[ks.length];
            for (int k = 0; k < ks.length; k++) ts[k] = m.get((char) ks[k]);
            keys[i] = ks;
            next[i] = ts;
        }
        int[] fail = new int[n];
        int[] dict = new int[n];
        Arrays.fill(dict, -1);
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int t : next[0]) {
            fail[t] = 0;
            queue.add(t);
        }
        while (!queue.isEmpty()) {
            int u = queue.poll();
            for (int k = 0; k < keys[u].length; k++) {
                int c = keys[u][k];
                int v = next[u][k];
                int f = fail[u];
                int target;
                while (true) {
                    int idx = Arrays.binarySearch(keys[f], c);
                    if (idx >= 0) {
                        target = next[f][idx];
                        break;
                    }
                    if (f == 0) {
                        target = 0;
                        break;
                    }
                    f = fail[f];
                }
                fail[v] = target;
                dict[v] = out.get(target) != null ? target : dict[target];
                queue.add(v);
            }
        }
        int[][] outputs = new int[n][];
        for (int i = 0; i < n; i++) {
            List<Integer> l = out.get(i);
            if (l == null) continue;
            outputs[i] = new int[l.size()];
            for (int k = 0; k < l.size(); k++) outputs[i][k] = l.get(k);
        }
        return new AhoCorasick(keys, next, fail, dict, outputs, lengths);
    }

    void search(CharSequence text, Sink sink) {
        int node = 0;
        for (int i = 0; i < text.length(); i++) {
            int c = text.charAt(i);
            while (true) {
                int idx = Arrays.binarySearch(keys[node], c);
                if (idx >= 0) {
                    node = next[node][idx];
                    break;
                }
                if (node == 0) break;
                node = fail[node];
            }
            for (int v = outputs[node] != null ? node : dictLink[node]; v >= 0; v = dictLink[v]) {
                for (int p : outputs[v]) sink.hit(p, i + 1 - patternLength[p], i + 1);
            }
        }
    }
}

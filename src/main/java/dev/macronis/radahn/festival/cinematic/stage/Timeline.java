package dev.macronis.radahn.festival.cinematic.stage;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Cues at fixed ticks plus tickers that run until they're done. Only ever touched by its stage's region thread. */
final class Timeline {

    private final TreeMap<Integer, List<Runnable>> cues = new TreeMap<>();
    private final List<int[]> ages = new ArrayList<>();
    private final List<Ticker> tickers = new ArrayList<>();
    private int tick;

    void at(int at, Runnable action) {
        cues.computeIfAbsent(Math.max(at, tick + 1), k -> new ArrayList<>(2)).add(action);
    }

    void add(Ticker ticker) {
        tickers.add(ticker);
        ages.add(new int[1]);
    }

    int now() {
        return tick;
    }

    boolean idle() {
        return cues.isEmpty() && tickers.isEmpty();
    }

    void step() {
        tick++;
        Map.Entry<Integer, List<Runnable>> next;
        while ((next = cues.firstEntry()) != null && next.getKey() <= tick) {
            cues.pollFirstEntry();
            for (Runnable r : next.getValue()) r.run();
        }
        // tickers added during this loop start right away
        for (int i = 0; i < tickers.size(); i++) {
            if (!tickers.get(i).tick(++ages.get(i)[0])) {
                tickers.remove(i);
                ages.remove(i--);
            }
        }
    }

    void clear() {
        cues.clear();
        tickers.clear();
        ages.clear();
    }
}

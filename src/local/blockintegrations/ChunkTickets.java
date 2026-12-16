package local.blockintegrations;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Bookkeeping of the chunk loaders' plugin chunk tickets (2.51.0). Two loaders may want the same chunk: the server gets
 * one ticket per chunk while at least one loader holds it and loses it when the last one lets go. The whole server
 * holds at most {@link #cap} chunks through loaders; a loader that asks for more gets its chunks in the order it asked
 * (centre first) until the cap is reached. Adding a ticket makes the server load the chunk at once, so new tickets wait
 * in a queue and {@link #tick} hands out at most a few per game tick (the start after a restart is spread the same way).
 */
final class ChunkTickets {
    /** One chunk of one world. */
    record ChunkRef(UUID world, int x, int z) {
    }

    /** The server side: add or remove this plugin's ticket. */
    interface Server {
        /** @return false when the world is gone (the chunk then counts as not held) */
        boolean add(ChunkRef chunk);

        void remove(ChunkRef chunk);
    }

    private final Server server;
    private final Map<ChunkRef, Set<BlockKey>> holders = new HashMap<>();
    private final Map<BlockKey, List<ChunkRef>> granted = new HashMap<>();
    /** Chunks granted but whose ticket is not on the server yet. */
    private final Deque<ChunkRef> pending = new ArrayDeque<>();
    private final Set<ChunkRef> pendingSet = new HashSet<>();
    private final Set<ChunkRef> placed = new HashSet<>();
    private int cap;

    ChunkTickets(Server server, int cap) {
        this.server = server;
        cap(cap);
    }

    synchronized void cap(int cap) {
        this.cap = Math.max(0, cap);
    }

    synchronized int cap() {
        return cap;
    }

    /** Distinct chunks held (or about to be held) by all loaders. */
    synchronized int heldChunks() {
        return holders.size();
    }

    /** Tickets that are really on the server now. */
    synchronized int placedTickets() {
        return placed.size();
    }

    synchronized int pendingTickets() {
        return pending.size();
    }

    /** The chunks granted to a loader (centre first); empty when it holds nothing. */
    synchronized List<ChunkRef> chunks(BlockKey loader) {
        return List.copyOf(granted.getOrDefault(loader, List.of()));
    }

    synchronized boolean holds(BlockKey loader) {
        return granted.containsKey(loader);
    }

    /** Whether the chunk's ticket is on the server (not only granted). */
    synchronized boolean placed(ChunkRef chunk) {
        return placed.contains(chunk);
    }

    /** Loaders that hold something. */
    synchronized Set<BlockKey> loaders() {
        return Set.copyOf(granted.keySet());
    }

    /**
     * Sets what a loader holds: chunks it no longer wants are let go at once, new ones are granted while the server cap
     * allows (a chunk another loader already holds costs nothing) and queued for {@link #tick}.
     *
     * @return the number of chunks the loader now holds
     */
    synchronized int request(BlockKey loader, List<ChunkRef> wanted) {
        Set<ChunkRef> want = new LinkedHashSet<>(wanted);
        List<ChunkRef> before = granted.getOrDefault(loader, List.of());
        for (ChunkRef chunk : before) if (!want.contains(chunk)) letGo(loader, chunk);
        List<ChunkRef> now = new ArrayList<>();
        for (ChunkRef chunk : want) {
            Set<BlockKey> who = holders.get(chunk);
            if (who != null) {
                who.add(loader);
                now.add(chunk);
                continue;
            }
            if (holders.size() >= cap) continue;
            Set<BlockKey> set = new HashSet<>();
            set.add(loader);
            holders.put(chunk, set);
            if (!placed.contains(chunk) && pendingSet.add(chunk)) pending.add(chunk);
            now.add(chunk);
        }
        if (now.isEmpty()) granted.remove(loader);
        else granted.put(loader, List.copyOf(now));
        return now.size();
    }

    /** The loader lets go of everything (fuel out, switched off, broken). */
    synchronized void release(BlockKey loader) {
        List<ChunkRef> before = granted.remove(loader);
        if (before != null) for (ChunkRef chunk : before) letGo(loader, chunk);
    }

    private void letGo(BlockKey loader, ChunkRef chunk) {
        Set<BlockKey> who = holders.get(chunk);
        if (who == null) return;
        who.remove(loader);
        if (!who.isEmpty()) return;
        holders.remove(chunk);
        if (pendingSet.remove(chunk)) pending.remove(chunk);
        if (placed.remove(chunk)) server.remove(chunk);
    }

    /** Places up to {@code budget} queued tickets; returns how many were placed. */
    synchronized int tick(int budget) {
        int done = 0;
        while (done < budget && !pending.isEmpty()) {
            ChunkRef chunk = pending.poll();
            pendingSet.remove(chunk);
            if (!holders.containsKey(chunk)) continue;
            if (server.add(chunk)) placed.add(chunk);
            done++;
        }
        return done;
    }

    /** Server stop or plugin disable: every ticket is removed, nothing is held any more. */
    synchronized void releaseAll() {
        for (ChunkRef chunk : placed) server.remove(chunk);
        placed.clear();
        pending.clear();
        pendingSet.clear();
        holders.clear();
        granted.clear();
    }

    /**
     * The chunks of a square of {@code side} chunks (1, 3, 5 ...) around the loader's chunk, centre first, then ring by
     * ring; {@code skip} leaves out chunks (relative offsets "dx,dz") the owner may not build in.
     */
    static List<ChunkRef> square(UUID world, int centreX, int centreZ, int side, Set<String> skip) {
        int radius = Math.max(0, (Math.max(1, side) - 1) / 2);
        List<ChunkRef> out = new ArrayList<>();
        out.add(new ChunkRef(world, centreX, centreZ));
        for (int ring = 1; ring <= radius; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) continue;
                    if (skip != null && skip.contains(dx + "," + dz)) continue;
                    out.add(new ChunkRef(world, centreX + dx, centreZ + dz));
                }
            }
        }
        return out;
    }
}

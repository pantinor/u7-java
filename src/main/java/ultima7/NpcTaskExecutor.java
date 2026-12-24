package ultima7;

import java.util.List;
import java.util.Queue;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class NpcTaskExecutor implements AutoCloseable {

    static final class Request {

        final int npcId, startX, startY, startZ, goalX, goalY, goalZ, tolerance;
        final int width, depth, height, centerX, centerY, radius;

        Request(int npcId, int startX, int startY, int startZ, int goalX, int goalY, int goalZ, int tolerance,
                int width, int depth, int height, int centerX, int centerY, int radius) {
            this.npcId = npcId;
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.goalX = goalX;
            this.goalY = goalY;
            this.goalZ = goalZ;
            this.tolerance = tolerance;
            this.width = width;
            this.depth = depth;
            this.height = height;
            this.centerX = centerX;
            this.centerY = centerY;
            this.radius = radius;
        }
    }

    static final class Result {

        final Request request;
        final List<NpcPathfinder.PathStep> path;

        Result(Request request, List<NpcPathfinder.PathStep> path) {
            this.request = request;
            this.path = path == null ? null : List.copyOf(path);
        }
    }

    private final NavigationMap map;
    private final ThreadPoolExecutor pool;
    private final Queue<Result> results = new ConcurrentLinkedQueue<>();

    NpcTaskExecutor(NavigationMap map) {
        this.map = map;
        int workers = Math.max(1, Math.min(4, Integer.getInteger("ultima7.npcWorkers", 4)));
        AtomicInteger ids = new AtomicInteger();
        pool = new ThreadPoolExecutor(workers, workers, 30, TimeUnit.SECONDS, new ArrayBlockingQueue<>(256), job -> {
            Thread thread = new Thread(job, "npc-path-" + ids.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        pool.allowCoreThreadTimeOut(true);
    }

    boolean submit(Request request) {
        try {
            pool.execute(() -> {
                List<NpcPathfinder.PathStep> path = null;
                try {
                    path = NpcPathfinder.calculate(map, request);
                } finally {
                    // A failed calculation must also release the NPC for a live retry.
                    if (!pool.isShutdown()) {
                        results.offer(new Result(request, path));
                    }
                }
            });
            return true;
        } catch (RejectedExecutionException full) {
            return false;
        }
    }

    Result poll() {
        return results.poll();
    }

    @Override
    public void close() {
        pool.shutdownNow();
        results.clear();
    }
}

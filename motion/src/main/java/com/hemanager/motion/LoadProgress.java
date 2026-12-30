package com.hemanager.motion;

/** One load attempt. File sizes are only known after each GET, so weight groups by work. */
public final class LoadProgress {
    public interface Listener {
        void update(int percent);
    }

    private final Listener listener;
    private double completed;
    private int last;

    public LoadProgress(Listener listener) {
        this.listener = listener;
    }

    // Live2D downloads references and texture pages concurrently.
    private synchronized void advance(double amount) {
        completed += amount;
        int percent = Math.min(99, (int) (completed + 1e-8));
        if (percent > last) {
            last = percent;
            listener.update(percent);
        }
    }

    public final class Part implements Library.TransferProgress {
        private final double weight;
        private double fraction;

        Part(double weight) {
            this.weight = weight;
        }

        public void report(long received, long total) {
            if (total > 0) update(Math.min(1, (double) received / total));
        }

        // Includes cache hits, unknown content length and absent optional files.
        public void finish() {
            update(1);
        }

        private void update(double next) {
            if (next <= fraction) return;
            advance(weight * (next - fraction));
            fraction = next;
        }
    }

    public Part part(double weight) {
        return new Part(weight);
    }

    public void configured() {
        advance(10);
    }
}

package toolkit.utilities;

import cwlib.singleton.ResourceSystem;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs a long operation off the EDT and shows a modal progress dialog so the window stays
 * responsive. Determinate when the item count is known ("Exporting plan 3 of 12"), indeterminate
 * otherwise. A Cancel button is shown only when the work can stop between items without leaving
 * a half-written file.
 *
 * UI updates always go through the EDT. This class does not show success or error dialogs —
 * callers keep their existing ones. In CLI / headless mode the work just runs on the current thread.
 */
public final class ProgressTask
{
    private ProgressTask() { }

    @FunctionalInterface
    public interface Work { void run(Progress progress) throws Exception; }

    public interface Progress
    {
        void message(String text);
        void indeterminate();
        void determinate(int max);
        void value(int value);
        /** Determinate update, e.g. message "Exporting plan 3 of 12", value 3, max 12. */
        default void item(int current, int total, String message)
        {
            determinate(total);
            value(current);
            if (message != null) message(message);
        }
        boolean cancelled();
        default void throwIfCancelled()
        {
            if (cancelled()) throw new CancellationException();
        }
    }

    public static final class Outcome
    {
        public final boolean cancelled;
        public final Exception error;

        Outcome(boolean cancelled, Exception error)
        {
            this.cancelled = cancelled;
            this.error = error;
        }

        public boolean ok() { return !cancelled && error == null; }
    }

    public static final Outcome OK = new Outcome(false, null);
    public static Outcome cancelled() { return new Outcome(true, null); }
    public static Outcome failed(Exception error) { return new Outcome(false, error); }

    /**
     * @param cancellable if true, a Cancel button appears; the work must check
     *                    {@link Progress#cancelled()} between items and must not write the
     *                    destination file until it has finished (or must write via temp + move)
     */
    public static Outcome run(Component parent, String title, String message, boolean cancellable,
                              Work work)
    {
        if (work == null) return OK;
        if (!ResourceSystem.GUI_MODE || GraphicsEnvironment.isHeadless())
            return runHeadless(work);

        if (!SwingUtilities.isEventDispatchThread())
        {
            Outcome[] out = { null };
            try
            {
                EventQueue.invokeAndWait(() -> out[0] = run(parent, title, message, cancellable, work));
            }
            catch (Exception ex)
            {
                return failed(ex instanceof java.lang.reflect.InvocationTargetException ite && ite.getCause() instanceof Exception e
                    ? e : ex);
            }
            return out[0];
        }

        Window owner = owner(parent);
        Dialog dialog = new Dialog(owner, title, message, cancellable);
        Outcome[] out = { OK };
        SwingWorker<Void, Void> worker = new SwingWorker<>()
        {
            @Override
            protected Void doInBackground()
            {
                try { work.run(dialog); }
                catch (CancellationException ex) { out[0] = cancelled(); }
                catch (Exception ex)
                {
                    if (dialog.cancelled()) out[0] = cancelled();
                    else out[0] = failed(ex);
                }
                if (dialog.cancelled() && out[0].ok()) out[0] = cancelled();
                return null;
            }

            @Override
            protected void done()
            {
                dialog.dispose();
            }
        };
        worker.execute();
        dialog.setVisible(true);
        return out[0];
    }

    private static Outcome runHeadless(Work work)
    {
        Headless progress = new Headless();
        try
        {
            work.run(progress);
            return progress.cancelled() ? cancelled() : OK;
        }
        catch (CancellationException ex) { return cancelled(); }
        catch (Exception ex) { return failed(ex); }
    }

    private static Window owner(Component parent)
    {
        if (parent instanceof Window w) return w;
        if (parent != null)
        {
            Window w = SwingUtilities.getWindowAncestor(parent);
            if (w != null) return w;
        }
        return toolkit.windows.Toolkit.INSTANCE;
    }

    /** A no-op progress handle for CLI / tests that only care about cancel. */
    public static final class Headless implements Progress
    {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        public volatile String message = "";
        public volatile int value, max = -1;
        public final java.util.List<String> messages = new java.util.concurrent.CopyOnWriteArrayList<>();

        public void cancel() { cancelled.set(true); }

        @Override public void message(String text)
        {
            this.message = text == null ? "" : text;
            messages.add(this.message);
        }
        @Override public void indeterminate() { max = -1; }
        @Override public void determinate(int max) { this.max = max; }
        @Override public void value(int value) { this.value = value; }
        @Override public boolean cancelled() { return cancelled.get(); }
    }

    static final class Dialog extends JDialog implements Progress
    {
        private final AtomicBoolean cancelled = new AtomicBoolean();
        private final JLabel status = new JLabel("Working...", SwingConstants.CENTER);
        private final JProgressBar bar = new JProgressBar();
        private final JButton cancel;

        Dialog(Window owner, String title, String message, boolean cancellable)
        {
            super(owner, title == null ? "Please wait" : title, ModalityType.APPLICATION_MODAL);
            setDefaultCloseOperation(cancellable ? DO_NOTHING_ON_CLOSE : DO_NOTHING_ON_CLOSE);
            setResizable(false);
            status.setText(message == null || message.isBlank() ? "Working..." : message);
            bar.setIndeterminate(true);
            bar.setPreferredSize(new Dimension(340, 16));

            JPanel body = new JPanel(new BorderLayout(8, 8));
            body.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));
            body.add(status, BorderLayout.NORTH);
            body.add(bar, BorderLayout.CENTER);

            if (cancellable)
            {
                cancel = new JButton("Cancel");
                cancel.setToolTipText("Stops after the current item. Nothing is written until the operation finishes.");
                cancel.addActionListener(e -> requestCancel());
                JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
                buttons.add(cancel);
                body.add(buttons, BorderLayout.SOUTH);
                addWindowListener(new WindowAdapter()
                {
                    @Override public void windowClosing(WindowEvent e) { requestCancel(); }
                });
            }
            else
            {
                cancel = null;
                setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
            }

            setContentPane(body);
            pack();
            setLocationRelativeTo(owner);
        }

        private void requestCancel()
        {
            if (!cancelled.compareAndSet(false, true)) return;
            if (cancel != null)
            {
                cancel.setEnabled(false);
                cancel.setText("Stopping...");
            }
            edt(() ->
            {
                String text = status.getText();
                if (text == null || !text.startsWith("Stopping"))
                    status.setText("Stopping after the current item...");
            });
        }

        @Override public void message(String text)
        {
            String shown = text == null ? "" : text;
            edt(() -> status.setText(shown));
        }

        @Override public void indeterminate()
        {
            edt(() ->
            {
                bar.setIndeterminate(true);
            });
        }

        @Override public void determinate(int max)
        {
            edt(() ->
            {
                bar.setIndeterminate(false);
                bar.setMaximum(Math.max(0, max));
            });
        }

        @Override public void value(int value)
        {
            edt(() ->
            {
                if (bar.isIndeterminate()) bar.setIndeterminate(false);
                bar.setValue(value);
            });
        }

        @Override public boolean cancelled() { return cancelled.get(); }

        private static void edt(Runnable update)
        {
            if (SwingUtilities.isEventDispatchThread()) update.run();
            else SwingUtilities.invokeLater(update);
        }
    }
}

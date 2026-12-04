package org.perazimchurch.app.ai.notes;

import java.util.List;

/**
 * Report preview (validation prototype, 2 Dec). The preview shows exactly what would be sent. Sending is disabled: there is no
 * pilot endpoint yet, so {@link #send} never sends anything and always reports "not available yet". Nothing is sent without the
 * user's explicit consent, and no consent can enable sending in this build.
 */
public final class ReportPreview {
    public static final String NOT_AVAILABLE_LABEL = "Sending not available yet";

    /** Result of a send attempt. */
    public enum SendResult { NOT_AVAILABLE, SENT }

    private ReportPreview() {}

    /** The exact text a report would contain: the user's notes and flags, in order. */
    public static String render(List<NotesStore.Note> notes, List<AdminFlagQueue.Flag> flags) {
        StringBuilder out = new StringBuilder();
        out.append("Report preview. ").append(NOT_AVAILABLE_LABEL).append(".\n\n");
        out.append("Notes (").append(notes.size()).append("):\n");
        for (NotesStore.Note n : notes) out.append("- ").append(n.text).append('\n');
        out.append("\nFlags for the admin (").append(flags.size()).append("):\n");
        for (AdminFlagQueue.Flag f : flags) {
            out.append("- ").append(f.question);
            if (!f.reason.isEmpty()) out.append(" (reason: ").append(f.reason).append(')');
            out.append('\n');
        }
        return out.toString();
    }

    /**
     * Attempts to send a report. Always returns NOT_AVAILABLE in this build: there is no endpoint, and the user's consent flag is
     * recorded by the caller but cannot enable sending here.
     */
    public static SendResult send(String preview, boolean userConsented) {
        return SendResult.NOT_AVAILABLE;
    }
}

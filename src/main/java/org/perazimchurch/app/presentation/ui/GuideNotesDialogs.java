package org.perazimchurch.app.presentation.ui;

import android.app.Activity;
import android.text.InputType;
import android.widget.EditText;
import android.widget.Toast;

import org.perazimchurch.app.ai.notes.AdminFlagQueue;
import org.perazimchurch.app.ai.notes.NotesStore;
import org.perazimchurch.app.ai.notes.ReportPreview;
import org.perazimchurch.app.core.concurrency.BoundedExecutors;
import org.perazimchurch.app.ui.theme.AppDialogs;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * On-phone notes, the user's own admin flags and the report preview (validation prototype, 2 Dec). Everything stays in the
 * app's private files. Nothing is sent: sending is "Sending not available yet" until a pilot endpoint exists.
 */
public final class GuideNotesDialogs {
    private GuideNotesDialogs() {}

    private static File storageDir(Activity activity) {
        File dir = new File(activity.getFilesDir(), "guide-notes");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        return dir;
    }

    /** Lists the user's notes; each note can be deleted, and a new note can be added. */
    public static void showNotes(final Activity activity) {
        BoundedExecutors.io().execute(() -> {
            final List<NotesStore.Note> notes;
            try {
                notes = new NotesStore(storageDir(activity)).list();
            } catch (IOException e) {
                toast(activity, "Your notes could not be read. Nothing was changed.");
                return;
            }
            activity.runOnUiThread(() -> showNoteList(activity, notes));
        });
    }

    private static void showNoteList(final Activity activity, final List<NotesStore.Note> notes) {
        List<String> items = new ArrayList<>();
        items.add("Add a note");
        for (NotesStore.Note note : notes) items.add(note.text);
        AppDialogs.builder(activity)
                .setTitle("My notes (" + notes.size() + "), kept on this phone")
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which == 0) askNewNote(activity);
                    else confirmDelete(activity, notes.get(which - 1));
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private static void askNewNote(final Activity activity) {
        final EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setHint("Write a note for yourself");
        AppDialogs.builder(activity)
                .setTitle("New note")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    final String text = input.getText().toString();
                    BoundedExecutors.io().execute(() -> {
                        String message;
                        try {
                            new NotesStore(storageDir(activity)).add(text, System.currentTimeMillis());
                            message = "Note saved on this phone.";
                        } catch (IllegalArgumentException e) {
                            message = "A note needs some text.";
                        } catch (IOException e) {
                            message = "The note could not be saved.";
                        }
                        toast(activity, message);
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void confirmDelete(final Activity activity, final NotesStore.Note note) {
        AppDialogs.builder(activity)
                .setTitle("Delete this note?")
                .setMessage(note.text)
                .setPositiveButton("Delete", (d, w) -> BoundedExecutors.io().execute(() -> {
                    String message;
                    try {
                        message = new NotesStore(storageDir(activity)).delete(note.id)
                                ? "Note deleted." : "That note was already deleted.";
                    } catch (IOException e) {
                        message = "The note could not be deleted.";
                    }
                    toast(activity, message);
                }))
                .setNegativeButton("Keep", null)
                .show();
    }

    /** Shows exactly what a report would contain: the notes and the queued flags. Sending is not available. */
    public static void showReportPreview(final Activity activity) {
        BoundedExecutors.io().execute(() -> {
            String preview;
            try {
                preview = ReportPreview.render(new NotesStore(storageDir(activity)).list(),
                        new AdminFlagQueue(storageDir(activity)).list());
            } catch (IOException e) {
                preview = null;
            }
            final String shown = preview;
            activity.runOnUiThread(() -> {
                if (shown == null) {
                    Toast.makeText(activity, "The report could not be read. Nothing was sent.", Toast.LENGTH_LONG).show();
                    return;
                }
                AppDialogs.builder(activity)
                        .setTitle("Report preview")
                        .setMessage(shown + "\nNothing is sent from this phone.")
                        .setNegativeButton("Close", null)
                        .show();
            });
        });
    }

    /** The user chose to flag this question for the admin. The flag is queued on this phone only; nothing is sent. */
    public static void flagForAdmin(final Activity activity, final String question) {
        AppDialogs.builder(activity)
                .setTitle("Flag this question for the admin?")
                .setMessage("The flag is kept in a queue on this phone only. This app does not send it.")
                .setPositiveButton("Flag", (d, w) -> BoundedExecutors.io().execute(() -> {
                    String message;
                    try {
                        new AdminFlagQueue(storageDir(activity)).add(question, "", System.currentTimeMillis());
                        message = "Flagged. It is queued on this phone and not sent.";
                    } catch (IllegalArgumentException e) {
                        message = "Nothing to flag.";
                    } catch (IOException e) {
                        message = "The flag could not be saved.";
                    }
                    toast(activity, message);
                }))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static void toast(final Activity activity, final String message) {
        activity.runOnUiThread(() -> Toast.makeText(activity, message, Toast.LENGTH_LONG).show());
    }
}

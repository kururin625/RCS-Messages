// SPDX-License-Identifier: GPL-2.0-or-later
// Messages (fork): the other files of a share of many files, kept w/ the chat they were shared to.
package dev.oddbyte.jivingjibe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Messages (fork): a share of many files puts its first file in the chat's draft; the others wait here and go out
 * right after the first one. They belong to that one chat and that one first file, so they can't go out from
 * another chat, or w/ another message after the first file was taken out of the draft. They're stored, so they
 * also survive an app restart, like the draft does.
 */
final class ShareQueue {
    /** The stored key, followed by the chat id: the first file's uri, then the waiting ones, one per line. */
    static final String KEY = "shq:";

    private ShareQueue() {
    }

    /**
     * Stores the waiting files of a share, in place of an older share's.
     * @param db     the store
     * @param thread the chat the files were shared to
     * @param first  the uri of the file in the draft, or null when the share has no file
     * @param rest   the uris of the other files
     */
    static void put(Db db, long thread, String first, List<String> rest) {
        if (first == null || rest.isEmpty()) {
            db.del(KEY + thread);
            return;
        }
        db.sv(KEY + thread, first + "\n" + String.join("\n", rest));
    }

    /**
     * Takes the files that wait for a file out of the store.
     * @param db     the store
     * @param thread the chat
     * @param first  the uri of the file that went out (or got scheduled), or null
     * @return the uris of the waiting files, empty when none wait for that file in that chat
     */
    static synchronized List<String> take(Db db, long thread, String first) {
        if (first == null) return new ArrayList<>();
        String[] files = Cid.nz(db.gv(KEY + thread)).split("\n");
        if (files.length < 2 || !files[0].equals(first)) return new ArrayList<>();
        db.del(KEY + thread);
        return new ArrayList<>(Arrays.asList(files).subList(1, files.length));
    }
}

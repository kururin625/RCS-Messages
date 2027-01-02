// SPDX-License-Identifier: GPL-2.0-or-later
// Messages (fork): takes the place a photo or video was taken out of the file before it's sent.
package dev.oddbyte.jivingjibe;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;

/**
 * Messages (fork): removes location data from photos and videos that go out (Settings > Privacy and safety > Remove location
 * metadata on media, on by default). The picture itself, its rotation, date and camera data stay as they are, and nothing is encoded again:
 * only the bytes that hold the location are blanked. The file on the phone isn't touched, just the copy that's sent.
 * <p>
 * Covered: the GPS block of Exif data (JPEG, PNG, WebP, HEIC, AVIF, TIFF / DNG), GPS fields and place names in XMP text,
 * the place names photo editors write (IPTC), and the location entries of MP4 / MOV / 3GP files, also of the short video inside a motion photo.
 */
final class LocationData {
    private static final String KEEP = "keep_location";
    private static final byte[] EXIF = {'E', 'x', 'i', 'f', 0, 0};
    private static final int TAG_GPS = 0x8825, TAG_EXIF = 0x8769, TAG_SUB = 0x14a, TAG_IPTC = 0x83bb;
    /** Bytes per value of each Exif value type (index = type number). */
    private static final int[] TYPE_SIZE = {0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4};
    private static final int MAX_XMP = 1 << 20;
    private static final String XMP_NAME = "(?:[A-Za-z0-9_-]+:[A-Za-z0-9_-]*(?:GPS|Gps|[Ll]atitude|[Ll]ongt?itude)[A-Za-z0-9_-]*"
            + "|photoshop:(?:City|State|Country)|Iptc4xmpCore:(?:Location|CountryCode)"
            + "|Iptc4xmpExt:(?:LocationShown|LocationCreated|City|Sublocation|ProvinceState|CountryName|CountryCode|WorldRegion|LocationName|LocationId))";
    /** The IPTC fields of record 2 that name a place: location code and name, city, part of the city, state, country code, country. */
    private static final int[] IPTC_PLACES = {26, 27, 90, 92, 95, 100, 101};
    private static final Pattern XMP_ATTR = Pattern.compile(XMP_NAME + "\\s*=\\s*(?:\"[^\"]*\"|'[^']*')");
    private static final Pattern XMP_ELEMENT = Pattern.compile("<(" + XMP_NAME + ")(?:\\s[^>]*)?(?:/>|>.*?</\\1\\s*>)", Pattern.DOTALL);

    private LocationData() {
    }

    /** True when the location is taken out of photos and videos before sending. */
    static boolean removes(Context cx) {
        return !cx.getSharedPreferences(Cid.PRF, 0).getBoolean(KEEP, false);
    }

    /** Stores the setting. */
    static void removes(Context cx, boolean on) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putBoolean(KEEP, !on).apply();
    }

    /**
     * Gives the bytes to send for a file: w/o its location when the setting is on.
     * @param cx   any context
     * @param file the file (may be changed in place)
     * @return the bytes to send
     * @throws IllegalStateException when the file has a location that can't be taken out, so it must not go out
     */
    static byte[] forSending(Context cx, byte[] file) {
        if (!removes(cx) || !isMedia(file)) return file;
        byte[] out = file;
        try {
            out = remove(file);
        } catch (RuntimeException ex) { // a broken file: the check below decides
            RcsClient.p("location: couldn't go through a " + file.length + " byte file: " + ex);
        }
        if (found(out)) {
            throw new IllegalStateException("The location couldn't be removed from this file. To send it anyway, turn off \"Remove location metadata on media\" in Settings > Privacy and safety.");
        }
        return out;
    }

    /** Asks Android's own readers whether a file still names a place. */
    private static boolean found(byte[] file) {
        if (isVideo(file)) {
            android.media.MediaMetadataRetriever reader = new android.media.MediaMetadataRetriever();
            try {
                reader.setDataSource(new Bytes(file));
                String at = reader.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_LOCATION);
                return at != null && !at.trim().isEmpty();
            } catch (RuntimeException ex) { // not playable here, so there's nothing it could read
                return false;
            } finally {
                try {
                    reader.release();
                } catch (java.io.IOException | RuntimeException ignored) {
                }
            }
        }
        try {
            return new android.media.ExifInterface(new ByteArrayInputStream(file)).getLatLong(new float[2]);
        } catch (java.io.IOException | RuntimeException ex) {
            return false;
        }
    }

    /** A file in memory, for the video reader. */
    private static final class Bytes extends android.media.MediaDataSource {
        private final byte[] file;

        Bytes(byte[] file) {
            this.file = file;
        }

        @Override
        public int readAt(long at, byte[] to, int off, int size) {
            if (at >= file.length) return -1;
            int n = (int) Math.min(size, file.length - at);
            System.arraycopy(file, (int) at, to, off, n);
            return n;
        }

        @Override
        public long getSize() {
            return file.length;
        }

        @Override
        public void close() {
        }
    }

    // ------------------------------------------------------------------ the formats

    private static boolean starts(byte[] b, int at, String magic) {
        if (at < 0 || at + magic.length() > b.length) return false;
        for (int k = 0; k < magic.length(); k++) if ((b[at + k] & 255) != magic.charAt(k)) return false;
        return true;
    }

    private static boolean isPng(byte[] b) {
        return starts(b, 0, "\u0089PNG\r\n\u001a\n");
    }

    private static boolean isTiff(byte[] b, int at) {
        return starts(b, at, "II*\0") || starts(b, at, "MM\0*");
    }

    private static boolean isBoxes(byte[] b) {
        return starts(b, 4, "ftyp") || starts(b, 4, "moov") || starts(b, 4, "mdat") || starts(b, 4, "wide") || starts(b, 4, "free");
    }

    private static boolean isPictureBoxes(byte[] b) {
        for (String brand : new String[]{"heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1", "avif", "avis"}) {
            if (starts(b, 4, "ftyp" + brand)) return true;
        }
        return false;
    }

    static boolean isVideo(byte[] b) {
        return isBoxes(b) && !isPictureBoxes(b);
    }

    /** True for the picture / video formats this class knows. */
    static boolean isMedia(byte[] b) {
        return starts(b, 0, "\u00ff\u00d8\u00ff") || isPng(b) || starts(b, 0, "GIF8") || isTiff(b, 0) || isBoxes(b)
                || starts(b, 0, "RIFF") && starts(b, 8, "WEBP");
    }

    /**
     * Blanks every location in a picture / video.
     * @param b the file, changed in place (a PNG comes back as a new array when one of its chunks had to go)
     * @return the file w/o location
     */
    static byte[] remove(byte[] b) {
        if (isPng(b)) return png(b);
        if (isTiff(b, 0)) tiff(b, 0, b.length);
        if (starts(b, 0, "RIFF")) webp(b);
        // Exif blocks are found by their header, wherever the format keeps them (a JPEG can hold several, a HEIC keeps
        // it as an item among the picture data)
        for (int at = find(b, EXIF, 0); at >= 0; at = find(b, EXIF, at + 1)) {
            if (isTiff(b, at + 6)) tiff(b, at + 6, b.length);
        }
        if (isPictureBoxes(b)) { // an Exif item may also have no header: a zero offset, then the TIFF data
            for (String head : new String[]{"\0\0\0\0II*\0\b\0\0\0", "\0\0\0\0MM\0*\0\0\0\b"}) {
                byte[] h = head.getBytes(StandardCharsets.ISO_8859_1);
                for (int at = find(b, h, 0); at >= 0; at = find(b, h, at + 1)) tiff(b, at + 4, b.length);
            }
        }
        xmp(b, 0, b.length);
        if (!isBoxes(b)) photoshop(b);
        if (isBoxes(b)) boxes(b, 0, b.length, 0);
        // the video of a motion photo sits behind the picture
        byte[] ftyp = {'f', 't', 'y', 'p'};
        for (int at = find(b, ftyp, 8); at >= 0; at = find(b, ftyp, at + 1)) {
            long size = at < 4 ? 0 : u32(b, at - 4, false);
            if (size >= 12 && size <= 256 && at - 4 + size < b.length) boxes(b, at - 4, b.length, 0);
        }
        return b;
    }

    // ------------------------------------------------------------------ Exif (TIFF)

    private static int u16(byte[] b, int at, boolean le) {
        return le ? b[at] & 255 | (b[at + 1] & 255) << 8 : (b[at] & 255) << 8 | b[at + 1] & 255;
    }

    private static long u32(byte[] b, int at, boolean le) {
        return le ? u16(b, at, true) | (long) u16(b, at + 2, true) << 16 : (long) u16(b, at, false) << 16 | u16(b, at + 2, false);
    }

    private static void put16(byte[] b, int at, int v, boolean le) {
        b[at + (le ? 0 : 1)] = (byte) v;
        b[at + (le ? 1 : 0)] = (byte) (v >> 8);
    }

    /** Takes the GPS block out of TIFF data that starts at {@code base}. */
    private static void tiff(byte[] b, int base, int end) {
        if (base + 8 > end) return;
        boolean le = b[base] == 'I';
        long dir = u32(b, base + 4, le);
        for (int n = 0; n < 32 && dir != 0; n++) dir = directory(b, base, end, dir, le, 0);
    }

    /** Takes the GPS block out of one directory and the ones under it; gives the offset of the next directory. */
    private static long directory(byte[] b, int base, int end, long off, boolean le, int depth) {
        long start = base + off;
        if (off < 8 || start + 2 > end || depth > 4) return 0;
        int at = (int) start, count = u16(b, at, le);
        if (count == 0 || at + 2L + count * 12L > end) return 0;
        for (int k = 0; k < count; k++) {
            int e = at + 2 + k * 12, tag = u16(b, e, le);
            long n = u32(b, e + 4, le), v = u32(b, e + 8, le);
            if (tag == TAG_EXIF) {
                directory(b, base, end, v, le, depth + 1);
            } else if (tag == TAG_SUB) {
                if (n == 1) directory(b, base, end, v, le, depth + 1);
                else for (int i = 0; i < Math.min(n, 16) && base + v + i * 4L + 4 <= end; i++)
                    directory(b, base, end, u32(b, (int) (base + v + i * 4L), le), le, depth + 1);
            } else if (tag == TAG_IPTC) {
                int type = u16(b, e + 2, le);
                long size = n * (type < TYPE_SIZE.length ? TYPE_SIZE[type] : 1);
                if (size > 4 && base + v + size <= end) iptc(b, (int) (base + v), (int) (base + v + size));
            } else if (tag == TAG_GPS) {
                blankDirectory(b, base, end, v, le);
                // the entry itself goes too: the later ones (and the link to the next directory) move up
                int tail = Math.min(end, at + 2 + count * 12 + 4);
                System.arraycopy(b, e + 12, b, e, tail - e - 12);
                Arrays.fill(b, tail - 12, tail, (byte) 0);
                put16(b, at, --count, le);
                k--;
            }
        }
        int next = at + 2 + count * 12;
        return next + 4 <= end ? u32(b, next, le) : 0;
    }

    /** Zeroes a GPS directory and the values it points to. */
    private static void blankDirectory(byte[] b, int base, int end, long off, boolean le) {
        long start = base + off;
        if (off < 8 || start + 2 > end) return;
        int at = (int) start, count = u16(b, at, le);
        if (count > 64) return; // GPS has 32 tags, so this is no GPS block
        for (int k = 0; k < count && at + 14L + k * 12L <= end; k++) {
            int e = at + 2 + k * 12, type = u16(b, e + 2, le);
            long size = u32(b, e + 4, le) * (type < TYPE_SIZE.length ? TYPE_SIZE[type] : 1), v = base + u32(b, e + 8, le);
            if (size > 4 && size <= 4096 && v >= base + 8 && v + size <= end) Arrays.fill(b, (int) v, (int) (v + size), (byte) 0);
        }
        Arrays.fill(b, at, (int) Math.min(end, at + 2L + count * 12L + 4), (byte) 0);
    }

    // ------------------------------------------------------------------ XMP text

    private static int find(byte[] b, byte[] what, int from) {
        outer:
        for (int at = Math.max(0, from), last = b.length - what.length; at <= last; at++) {
            for (int k = 0; k < what.length; k++) if (b[at + k] != what[k]) continue outer;
            return at;
        }
        return -1;
    }

    /** Blanks the GPS fields of every XMP text between two offsets w/ spaces. */
    private static void xmp(byte[] b, int from, int to) {
        byte[] open = "<x:xmpmeta".getBytes(StandardCharsets.US_ASCII), close = "</x:xmpmeta".getBytes(StandardCharsets.US_ASCII);
        for (int at = find(b, open, from); at >= 0 && at < to; at = find(b, open, at + 1)) {
            int end = find(b, close, at);
            if (end < 0 || end > to || end - at > MAX_XMP) end = Math.min(to, at + MAX_XMP);
            String text = new String(b, at, end - at, StandardCharsets.ISO_8859_1);
            for (Pattern p : new Pattern[]{XMP_ELEMENT, XMP_ATTR}) {
                Matcher m = p.matcher(text);
                while (m.find()) Arrays.fill(b, at + m.start(), at + m.end(), (byte) ' ');
            }
        }
    }

    // ------------------------------------------------------------------ IPTC (place names from photo editors)

    /** Finds the IPTC blocks photo editors add, and blanks the place names in them. */
    private static void photoshop(byte[] b) {
        byte[] head = {'8', 'B', 'I', 'M', 4, 4};
        for (int at = find(b, head, 0); at >= 0; at = find(b, head, at + 1)) {
            if (at + 7 > b.length) return;
            int name = 1 + (b[at + 6] & 255), data = at + 6 + name + (name & 1); // the name is padded to an even length
            if (data + 4 > b.length) return;
            long size = u32(b, data, false);
            iptc(b, data + 4, (int) Math.min(b.length, data + 4 + size));
        }
    }

    /** Goes through a row of IPTC fields, and fills the ones that name a place w/ spaces. */
    private static void iptc(byte[] b, int from, int to) {
        for (int at = from; at + 5 <= to && b[at] == 0x1c; ) {
            int record = b[at + 1] & 255, field = b[at + 2] & 255, size = u16(b, at + 3, false), data = at + 5;
            if (size > 0x7fff || data + size > to) return;
            if (record == 2) for (int place : IPTC_PLACES) if (field == place) Arrays.fill(b, data, data + size, (byte) ' ');
            at = data + size;
        }
    }

    // ------------------------------------------------------------------ PNG and WebP

    /** Goes through the chunks of a PNG: Exif gets its GPS block blanked, text that holds a location is dropped. */
    private static byte[] png(byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        out.write(b, 0, 8);
        int at = 8;
        while (at + 12 <= b.length) {
            long size = u32(b, at, false);
            if (at + 12 + size > b.length) break;
            int data = at + 8, end = (int) (data + size);
            boolean drop = false;
            if (starts(b, at + 4, "eXIf")) {
                tiff(b, data, end);
            } else if (starts(b, at + 4, "iTXt") || starts(b, at + 4, "tEXt") || starts(b, at + 4, "zTXt")) {
                // other programs pack Exif / XMP as (compressed) text here, which viewers hardly read: it goes
                drop = starts(b, data, "Raw profile type ");
                if (starts(b, data, "XML:com.adobe.xmp\0")) {
                    if (data + 18 < end && b[data + 18] != 0) drop = true; // compressed
                    else xmp(b, data, end);
                }
            }
            if (!drop) {
                CRC32 crc = new CRC32();
                crc.update(b, at + 4, (int) size + 4);
                long sum = crc.getValue();
                for (int k = 0; k < 4; k++) b[end + k] = (byte) (sum >> 24 - k * 8);
                out.write(b, at, (int) size + 12);
            }
            at = end + 4;
        }
        out.write(b, at, b.length - at);
        return out.toByteArray();
    }

    /** Finds the Exif chunk of a WebP (its data may start w/o the Exif header). */
    private static void webp(byte[] b) {
        for (long at = 12; at + 8 <= b.length; ) {
            long size = u32(b, (int) at + 4, true), end = Math.min(b.length, at + 8 + size);
            if (starts(b, (int) at, "EXIF") && isTiff(b, (int) at + 8)) tiff(b, (int) at + 8, (int) end);
            at += 8 + size + (size & 1);
        }
    }

    // ------------------------------------------------------------------ MP4 / MOV / 3GP boxes

    /** Goes through a row of boxes, and blanks the ones that hold a location. */
    private static void boxes(byte[] b, int from, int to, int depth) {
        if (depth > 8) return;
        for (long at = from; at + 8 <= to; ) {
            int p = (int) at, head = 8;
            long size = u32(b, p, false);
            if (size == 1 && at + 16 <= to) {
                size = u32(b, p + 8, false) << 32 | u32(b, p + 12, false);
                head = 16;
            } else if (size == 0) {
                size = to - at;
            }
            if (size < head || size > to - at) return;
            int data = p + head, end = (int) (at + size);
            if (starts(b, p + 4, "\u00a9xyz") || starts(b, p + 4, "loci") || starts(b, p + 4, "gps ")) {
                System.arraycopy(new byte[]{'f', 'r', 'e', 'e'}, 0, b, p + 4, 4);
                Arrays.fill(b, data, end, (byte) 0);
            } else if (starts(b, p + 4, "moov") || starts(b, p + 4, "udta") || starts(b, p + 4, "trak")
                    || starts(b, p + 4, "ilst") || starts(b, p + 4, "mpvd")) {
                boxes(b, data, end, depth + 1);
            } else if (starts(b, p + 4, "meta")) {
                int inner = starts(b, data + 4, "hdlr") ? data : data + 4; // MP4 has 4 bytes of version first, MOV not
                keyed(b, inner, end);
                boxes(b, inner, end, depth + 1);
            }
            at += size;
        }
    }

    /** Blanks the values of a {@code meta} box whose key names a location (iPhones store it that way). */
    private static void keyed(byte[] b, int from, int to) {
        int keys = child(b, from, to, "keys"), list = child(b, from, to, "ilst");
        if (keys < 0 || list < 0) return;
        int keysEnd = (int) Math.min(to, keys + u32(b, keys, false)), listEnd = (int) Math.min(to, list + u32(b, list, false));
        java.util.HashSet<Long> places = new java.util.HashSet<>();
        long n = 1;
        for (int at = keys + 16; at + 8 <= keysEnd; n++) {
            long size = u32(b, at, false);
            if (size < 8 || at + size > keysEnd) break;
            String name = new String(b, at + 8, (int) size - 8, StandardCharsets.ISO_8859_1).toLowerCase(java.util.Locale.ROOT);
            if (name.contains("location") || name.contains("gps")) places.add(n);
            at += (int) size;
        }
        for (int at = list + 8; at + 8 <= listEnd; ) {
            long size = u32(b, at, false);
            if (size < 8 || at + size > listEnd) break;
            // the value sits in a data box: size, "data", type, locale, then the value itself
            if (places.contains(u32(b, at + 4, false)) && size > 24) Arrays.fill(b, at + 24, (int) (at + size), (byte) ' ');
            at += (int) size;
        }
    }

    /** The offset of the first box of a type in a row of boxes, or -1. */
    private static int child(byte[] b, int from, int to, String type) {
        for (long at = from; at + 8 <= to; ) {
            long size = u32(b, (int) at, false);
            if (size < 8 || at + size > to) return -1;
            if (starts(b, (int) at + 4, type)) return (int) at;
            at += size;
        }
        return -1;
    }
}

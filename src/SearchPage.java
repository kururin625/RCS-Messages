// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
// Messages (fork): the search page of the chat list in the Material You look.
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.TypefaceSpan;
import android.util.LruCache;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Messages (fork): searches chats, messages, photos and links at once. Each kind has its own section with the first few
 * results and See all. A tap on a message, photo or link opens its chat at that message. Before anything is typed the
 * page shows recent chats, photos and links.
 */
final class SearchPage {
    /** What the page needs from the app. */
    interface Host {
        /** Keeps the typed text, so it's still there after the screen turns. */
        void typed(String text);

        /** The chats that can be found, newest first, or null while the app still reads them. */
        List<ChatInfo> chats();

        /** The round picture of a chat. */
        View avatar(ChatInfo chat, int side);

        /** Words a message time, like 14:20 or Dec 30. */
        String time(long time);

        /** Tells if a typed number is in one of these numbers. */
        boolean numberMatches(String typed, String[] numbers);

        /** Opens a chat, at a message when {@code place} isn't null. */
        void open(long chat, long[] place);
    }

    /** One chat, as the page shows it. */
    static final class ChatInfo {
        final long id;
        final String title;
        final String[] members;
        final String preview;
        final long time;
        /** The contact's picture, or null. */
        final Bitmap photo;
        /** The color behind the letter when there's no picture. */
        final int fill;

        ChatInfo(long id, String title, String[] members, String preview, long time, Bitmap photo, int fill) {
            this.id = id;
            this.title = title;
            this.members = members;
            this.preview = preview;
            this.time = time;
            this.photo = photo;
            this.fill = fill;
        }
    }

    /** Everything one search found. */
    private static final class Results {
        String typed = "";
        List<String> words = new ArrayList<>();
        Map<Long, ChatInfo> chatsById = new HashMap<>();
        List<ChatInfo> chats = new ArrayList<>();
        List<MessageSearch.Found> messages = new ArrayList<>();
        List<MessageSearch.Found> photos = new ArrayList<>();
        List<MessageSearch.Found> links = new ArrayList<>();
    }

    private static final int NO_SECTION = 0, CHATS = 1, MESSAGES = 2, PHOTOS = 3, LINKS = 4;
    private static final int PHOTOS_PER_ROW = 3;
    private static final ExecutorService SEARCHER = Executors.newSingleThreadExecutor();
    private static final ExecutorService PHOTO_LOADER = Executors.newFixedThreadPool(2);
    private static final LruCache<String, Bitmap> PHOTO_CACHE = new LruCache<>(90);

    final LinearLayout view;
    final EditText field;

    private final Context cx;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable searchNow = this::refresh;
    private final UiHelper.Press clearButton;
    private final ScrollView scroller;
    private final LinearLayout body;
    private final View emptyCard;
    /** Counts the searches, so a slow old one can't replace a newer one. */
    private volatile int searchNumber;
    private Results results = new Results();
    /** The section that See all opened. */
    private int openSection = NO_SECTION;
    private int scrollBefore;

    /**
     * Builds the page.
     * @param cx    the activity
     * @param host  the app side
     * @param back  leaves the search
     * @param typed the text to start with
     */
    SearchPage(Context cx, Host host, Runnable back, String typed) {
        this.cx = cx;
        this.host = host;
        view = UiHelper.column(cx);
        field = UiHelper.field(cx, "Search messages");
        field.setText(typed);
        field.setSelection(field.length());
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setContentDescription("Search messages");
        field.setBackground(null);
        field.setPadding(0, 0, 0, 0);
        clearButton = UiHelper.iconButton(cx, "close", "Clear", 0, UiHelper.DIM, () -> {
            field.setText("");
            showKeyboard();
        });
        clearButton.setVisibility(field.length() > 0 ? View.VISIBLE : View.INVISIBLE);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            main.removeCallbacks(searchNow);
            refresh();
            hideKeyboard();
            return true;
        });
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                host.typed(s.toString());
                clearButton.setVisibility(s.length() > 0 ? View.VISIBLE : View.INVISIBLE);
                openSection = NO_SECTION;
                main.removeCallbacks(searchNow);
                main.postDelayed(searchNow, 180);
            }
        });
        LinearLayout pill = UiHelper.across(cx);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(You.round(cx, You.CARD, 28));
        pill.setPadding(dp(4), 0, dp(4), 0);
        pill.addView(UiHelper.iconButton(cx, "back", "Close search", 0, UiHelper.TEXT, back), new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(0, dp(56), 1f);
        fieldParams.setMargins(dp(8), 0, dp(4), 0);
        pill.addView(field, fieldParams);
        pill.addView(clearButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams pillParams = new LinearLayout.LayoutParams(-1, -2);
        pillParams.setMargins(dp(16), dp(8), dp(16), dp(8));
        view.addView(pill, pillParams);

        body = UiHelper.column(cx);
        body.setPadding(dp(16), 0, dp(16), dp(24));
        scroller = UiHelper.scroll(cx, body);
        scroller.setClipToPadding(false);
        scroller.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_MOVE) hideKeyboard();
            return false;
        });
        FrameLayout frame = new FrameLayout(cx);
        frame.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        emptyCard = You.empty(cx, "", null);
        frame.addView(emptyCard);
        view.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1f));
    }

    /** Opens the keyboard on the field. */
    void showKeyboard() {
        field.requestFocus();
        main.post(() -> cx.getSystemService(InputMethodManager.class).showSoftInput(field, 0));
    }

    private void hideKeyboard() {
        cx.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
        field.clearFocus();
    }

    /**
     * Goes from See all back to all sections.
     * @return false when no section was open
     */
    boolean back() {
        if (openSection == NO_SECTION) return false;
        openSection = NO_SECTION;
        draw();
        int place = scrollBefore;
        scroller.post(() -> scroller.scrollTo(0, place));
        return true;
    }

    /** Searches again for the typed text, and shows what it finds. */
    void refresh() {
        List<ChatInfo> chats = host.chats();
        if (chats == null) return; // the app calls again once it has read the chats
        int number = ++searchNumber;
        String typed = field.getText().toString().trim();
        SEARCHER.execute(() -> {
            if (number != searchNumber) return;
            Results found;
            String problem = "";
            try {
                found = search(typed, chats);
            } catch (RuntimeException ex) {
                RcsClient.err("searching messages", ex);
                found = new Results();
                problem = "The search didn't work. Check that Messages is the default SMS app.";
            }
            Results shown = found;
            String note = problem;
            main.post(() -> {
                if (number != searchNumber) return;
                boolean sameSearch = shown.typed.equals(results.typed);
                results = shown;
                draw();
                if (!sameSearch) scroller.scrollTo(0, 0);
                if (!note.isEmpty()) showEmpty(note);
            });
        });
    }

    private Results search(String typed, List<ChatInfo> chats) {
        Results found = new Results();
        found.typed = typed;
        found.words = MessageSearch.words(typed);
        boolean searching = !found.words.isEmpty();
        for (ChatInfo chat : chats) {
            found.chatsById.put(chat.id, chat);
            if (!searching || chatMatches(chat, found)) found.chats.add(chat);
        }
        MessageSearch search = new MessageSearch(cx.getApplicationContext(), Db.one(cx.getApplicationContext()));
        if (searching) {
            for (MessageSearch.Found message : search.messages(found.words)) {
                if (found.chatsById.containsKey(message.chat)) found.messages.add(message);
            }
        }
        for (MessageSearch.Found photo : search.photos()) if (belongs(photo, found)) found.photos.add(photo);
        for (MessageSearch.Found link : search.links()) if (belongs(link, found)) found.links.add(link);
        return found;
    }

    private boolean chatMatches(ChatInfo chat, Results found) {
        return MessageSearch.holdsAll(chat.title, found.words) || host.numberMatches(found.typed, chat.members);
    }

    /** A photo or link is found by its own text or by the chat it's in. */
    private boolean belongs(MessageSearch.Found message, Results found) {
        ChatInfo chat = found.chatsById.get(message.chat);
        if (chat == null) return false; // in the trash
        return found.words.isEmpty() || MessageSearch.holdsAll(message.text, found.words) || chatMatches(chat, found);
    }

    private void draw() {
        body.removeAllViews();
        boolean searching = !results.words.isEmpty();
        if (!searching && openSection == NO_SECTION) {
            if (!results.chats.isEmpty()) drawRecentChats();
        } else if (shows(CHATS)) {
            drawRows(CHATS, "Conversations", results.chats.size(), 3, k -> chatRow(results.chats.get(k)));
        }
        if (shows(MESSAGES)) drawRows(MESSAGES, "Messages", results.messages.size(), 6, k -> messageRow(results.messages.get(k)));
        if (shows(PHOTOS)) drawPhotos();
        if (shows(LINKS)) drawRows(LINKS, "Links", results.links.size(), 3, k -> linkRow(results.links.get(k)));
        boolean nothing = body.getChildCount() == 0;
        if (nothing) showEmpty(searching ? "No results for \"" + results.typed + "\"" : "Your chats, photos and links show here");
        else emptyCard.setVisibility(View.GONE);
    }

    private boolean shows(int section) {
        return openSection == NO_SECTION || openSection == section;
    }

    private void showEmpty(String text) {
        You.emptyText(emptyCard, text);
        emptyCard.setVisibility(View.VISIBLE);
    }

    /** Adds a section title, with See all when there's more than the page shows. */
    private void addTitle(int section, String words, boolean more) {
        LinearLayout line = UiHelper.across(cx);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(dp(48));
        line.setPadding(dp(4), 0, 0, 0);
        TextView title = UiHelper.text(cx, words, UiHelper.PRIMARY, false);
        You.size(title, 14);
        title.setTypeface(You.medium());
        title.setAccessibilityHeading(true);
        line.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        if (more || openSection == section) {
            boolean open = openSection == section;
            TextView button = UiHelper.text(cx, open ? "Show less" : "See all", UiHelper.PRIMARY, false);
            You.size(button, 14);
            button.setTypeface(You.medium());
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(dp(48));
            button.setPadding(dp(12), 0, dp(12), 0);
            button.setBackground(You.ripple(null, You.round(cx, 0xffffffff, 24)));
            button.setContentDescription(open ? "Show less" : "See all " + words.toLowerCase(java.util.Locale.ROOT));
            button.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(View v, android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(v, info);
                    info.setClassName("android.widget.Button");
                }
            });
            button.setOnClickListener(v -> {
                if (open) {
                    back();
                    return;
                }
                scrollBefore = scroller.getScrollY();
                openSection = section;
                hideKeyboard();
                draw();
                scroller.scrollTo(0, 0);
            });
            line.addView(button);
        }
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, -2);
        lineParams.topMargin = body.getChildCount() == 0 ? 0 : dp(8);
        body.addView(line, lineParams);
    }

    private void drawRows(int section, String title, int count, int few, java.util.function.IntFunction<LinearLayout> row) {
        if (count == 0) return;
        int shown = openSection == section ? count : Math.min(few, count);
        addTitle(section, title, count > shown);
        for (int k = 0; k < shown; k++) {
            LinearLayout one = row.apply(k);
            float top = dp(k == 0 ? 24 : 4), bottom = dp(k == shown - 1 ? 24 : 4);
            GradientDrawable face = new GradientDrawable();
            face.setColor(You.CARD);
            face.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
            one.setBackground(You.ripple(face, null));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = k == 0 ? 0 : dp(2);
            body.addView(one, rowParams);
        }
    }

    /** The newest chats as a line of pictures with names, before anything is typed. */
    private void drawRecentChats() {
        addTitle(CHATS, "Recent", results.chats.size() > 10);
        LinearLayout line = UiHelper.across(cx);
        for (ChatInfo chat : results.chats.subList(0, Math.min(10, results.chats.size()))) {
            LinearLayout person = UiHelper.column(cx);
            person.setGravity(Gravity.CENTER_HORIZONTAL);
            person.setPadding(dp(4), dp(8), dp(4), dp(8));
            person.setBackground(You.ripple(null, You.round(cx, 0xffffffff, 16)));
            person.addView(host.avatar(chat, 56), new LinearLayout.LayoutParams(dp(56), dp(56)));
            TextView name = UiHelper.line(cx, chat.title, UiHelper.TEXT, false);
            You.size(name, 12);
            name.setGravity(Gravity.CENTER);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(-1, -2);
            nameParams.topMargin = dp(6);
            person.addView(name, nameParams);
            person.setContentDescription(chat.title);
            person.setOnClickListener(v -> open(chat.id, null));
            line.addView(person, new LinearLayout.LayoutParams(dp(80), -2));
        }
        HorizontalScrollView sideways = new HorizontalScrollView(cx);
        sideways.setHorizontalScrollBarEnabled(false);
        sideways.addView(line);
        body.addView(sideways, new LinearLayout.LayoutParams(-1, -2));
    }

    private LinearLayout chatRow(ChatInfo chat) {
        LinearLayout row = row(host.avatar(chat, 40), marked(chat.title), chat.preview, host.time(chat.time), 1);
        row.setContentDescription(chat.title);
        row.setOnClickListener(v -> open(chat.id, null));
        return row;
    }

    private LinearLayout messageRow(MessageSearch.Found message) {
        ChatInfo chat = results.chatsById.get(message.chat);
        String words = (message.mine ? "You: " : "") + aroundMatch(message.text);
        LinearLayout row = row(host.avatar(chat, 40), chat.title, marked(words), host.time(message.time()), 2);
        row.setContentDescription(chat.title + ", " + host.time(message.time()) + ", " + words);
        row.setOnClickListener(v -> open(message.chat, message.place));
        return row;
    }

    private LinearLayout linkRow(MessageSearch.Found message) {
        ChatInfo chat = results.chatsById.get(message.chat);
        Uri link = Uri.parse(message.link);
        String site = Cid.nz(link.getHost()).replaceFirst("^www\\.", "");
        FrameLayout icon = new FrameLayout(cx);
        icon.setBackground(You.oval(You.SEC_C));
        icon.addView(UiHelper.glyphView(cx, "link", You.ON_SEC_C, 1), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        String address = message.link.replaceFirst("(?i)^https?://(www\\.)?", "");
        LinearLayout row = row(icon, marked(site), marked(address + "\n" + chat.title), host.time(message.time()), 2);
        row.setContentDescription("Link to " + site + ", " + chat.title + ", " + host.time(message.time()));
        row.setOnClickListener(v -> open(message.chat, message.place));
        return row;
    }

    private void drawPhotos() {
        int count = results.photos.size();
        if (count == 0) return;
        int shown = openSection == PHOTOS ? count : Math.min(2 * PHOTOS_PER_ROW, count);
        addTitle(PHOTOS, "Photos", count > shown);
        int gap = dp(4);
        int side = (cx.getResources().getDisplayMetrics().widthPixels - dp(32) - gap * (PHOTOS_PER_ROW - 1)) / PHOTOS_PER_ROW;
        LinearLayout line = null;
        for (int k = 0; k < shown; k++) {
            if (k % PHOTOS_PER_ROW == 0) {
                line = UiHelper.across(cx);
                LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, side);
                lineParams.topMargin = k == 0 ? 0 : gap;
                body.addView(line, lineParams);
            }
            LinearLayout.LayoutParams photoParams = new LinearLayout.LayoutParams(0, side, 1f);
            photoParams.setMarginStart(k % PHOTOS_PER_ROW == 0 ? 0 : gap);
            line.addView(photoCell(results.photos.get(k), side), photoParams);
        }
        for (int k = shown; k % PHOTOS_PER_ROW != 0; k++) {
            LinearLayout.LayoutParams spaceParams = new LinearLayout.LayoutParams(0, side, 1f);
            spaceParams.setMarginStart(gap);
            line.addView(new View(cx), spaceParams);
        }
    }

    private View photoCell(MessageSearch.Found message, int side) {
        ImageView cell = new ImageView(cx);
        cell.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cell.setBackgroundColor(You.CARD);
        cell.setForeground(You.ripple(null, You.round(cx, 0xffffffff, 12)));
        cell.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        cell.setClipToOutline(true);
        cell.setContentDescription("Photo, " + results.chatsById.get(message.chat).title + ", " + host.time(message.time()));
        cell.setOnClickListener(v -> open(message.chat, message.place));
        String key = message.photo.toString();
        Bitmap ready = PHOTO_CACHE.get(key);
        if (ready != null) {
            cell.setImageBitmap(ready);
            return cell;
        }
        int number = searchNumber;
        PHOTO_LOADER.execute(() -> {
            if (number != searchNumber) return; // a newer search replaced this page
            try {
                Bitmap photo = Chat.decode(cx, message.photo, side * 3 / 2);
                PHOTO_CACHE.put(key, photo);
                main.post(() -> cell.setImageBitmap(photo));
            } catch (IOException | RuntimeException ex) {
                RcsClient.p("search: a photo didn't load: " + ex.getMessage());
                main.post(() -> {
                    cell.setScaleType(ImageView.ScaleType.CENTER);
                    cell.setImageDrawable(new UiHelper.Glyph(cx, "image", UiHelper.DIM, 1));
                });
            }
        });
        return cell;
    }

    private void open(long chat, long[] place) {
        hideKeyboard();
        host.open(chat, place);
    }

    /** Cuts a long message so that the first match is near the start. */
    private String aroundMatch(String text) {
        String line = text.replaceAll("\\s+", " ").trim();
        int first = Integer.MAX_VALUE;
        for (String word : results.words) {
            int at = MessageSearch.indexOf(line, word, 0);
            if (at >= 0) first = Math.min(first, at);
        }
        if (first == Integer.MAX_VALUE || first <= 40) return line;
        int start = line.indexOf(' ', first - 25);
        return "\u2026" + line.substring(start < 0 || start >= first ? first : start + 1);
    }

    /** Colors every match in a text. */
    private CharSequence marked(String text) {
        if (results.words.isEmpty()) return text;
        SpannableString marked = new SpannableString(text);
        for (String word : results.words) {
            for (int at = MessageSearch.indexOf(text, word, 0); at >= 0; at = MessageSearch.indexOf(text, word, at + word.length())) {
                marked.setSpan(new ForegroundColorSpan(UiHelper.PRIMARY), at, at + word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                marked.setSpan(new TypefaceSpan(You.medium()), at, at + word.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return marked;
    }

    /** A result row: a 40dp picture, a title with the time at the end, and up to {@code lines} lines under it. */
    private LinearLayout row(View lead, CharSequence title, CharSequence under, String time, int lines) {
        LinearLayout row = UiHelper.across(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(68));
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.addView(lead, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView first = UiHelper.line(cx, "", UiHelper.TEXT, false);
        first.setText(title);
        first.setEllipsize(TextUtils.TruncateAt.END);
        You.size(first, 16);
        TextView when = UiHelper.line(cx, time, UiHelper.DIM, false);
        You.size(when, 12);
        LinearLayout top = UiHelper.across(cx);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams firstParams = new LinearLayout.LayoutParams(0, -2, 1f);
        firstParams.setMarginEnd(dp(8));
        top.addView(first, firstParams);
        top.addView(when);
        TextView second = UiHelper.text(cx, "", UiHelper.DIM, false);
        second.setText(under);
        second.setMaxLines(lines);
        second.setEllipsize(TextUtils.TruncateAt.END);
        You.size(second, 14);
        second.setPadding(0, dp(2), 0, 0);
        LinearLayout words = UiHelper.column(cx, top, second);
        LinearLayout.LayoutParams wordsParams = new LinearLayout.LayoutParams(0, -2, 1f);
        wordsParams.setMarginStart(dp(16));
        row.addView(words, wordsParams);
        return row;
    }

    private int dp(float v) {
        return You.dp(cx, v);
    }
}

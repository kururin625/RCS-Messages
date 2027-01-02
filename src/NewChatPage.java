// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
// Messages (fork): the New conversation page in the Material You look.
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.telephony.PhoneNumberUtils;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Messages (fork): who to write to. The To field stays on top and the contacts scroll under it. A tap on a contact
 * opens the chat right away. While several people are picked (a new group, people to add, a share), a tap picks the
 * contact instead: it gets a check and a chip under the field, and a floating button finishes.
 */
final class NewChatPage {
    /** What the page needs from the app. */
    interface Host {
        /** The picked numbers, in order. The page adds and removes here. */
        ArrayList<String> picked();

        /** The name to show for a number. */
        String name(String number);

        /** The letter avatar of a contact. */
        View avatar(String number, String name, int side);

        /** Reads the contacts that match a text, then calls {@link #showContacts}. */
        void search(String typed);

        /** Opens the chat with one number. */
        void openChat(String number);

        /** Finishes with everyone picked or typed. */
        void finish();

        /** Moves the typed numbers into the picked ones, or shows what's wrong with them. */
        boolean pickTyped();

        /** Asks for the contacts permission. */
        void allowContacts();
    }

    /** One number of a contact, as the page shows it. */
    static final class Contact {
        final String name;
        final String number;
        /** The contact's id, or empty. */
        final String id;
        /** What kind of number it is, like Mobile or Work. */
        final String kind;
        /** The contact's picture, or null. */
        final Bitmap photo;

        Contact(String name, String number, String id, String kind, Bitmap photo) {
            this.name = name.isEmpty() ? number : name;
            this.number = number;
            this.id = id;
            this.kind = kind;
            this.photo = photo;
        }
    }

    final LinearLayout view;
    final EditText field;
    final TextView error;

    private final Context cx;
    private final Host host;
    private final HorizontalScrollView chipScroller;
    private final LinearLayout chips;
    private final View groupRow;
    private final TextView contactsTitle;
    private final LinearLayout list;
    private final UiHelper.Press fieldButton;
    private final UiHelper.Press finishButton;
    private final TextView title;
    /** True while a tap picks people instead of opening a chat. */
    private boolean picking;
    private boolean numberPad;
    private List<Contact> contacts = new ArrayList<>();
    private String contactsFor = "";
    private final HashSet<String> openContacts = new HashSet<>();
    private final HashSet<String> chipsShown = new HashSet<>();

    /**
     * Builds the page.
     * @param cx          the activity
     * @param host        the app side
     * @param back        leaves the page
     * @param titleText   the page title
     * @param finishLabel the floating button's label
     * @param picking     true to pick several people from the start
     * @param groups      true to offer Create group
     * @param simRow      the SIM choice, or a hidden view with one SIM
     */
    NewChatPage(Context cx, Host host, Runnable back, String titleText, String finishLabel, boolean picking, boolean groups, View simRow) {
        this.cx = cx;
        this.host = host;
        this.picking = picking;
        view = UiHelper.column(cx);
        LinearLayout bar = UiHelper.bar(cx, back, "Back", null, titleText);
        title = (TextView) bar.getChildAt(1);
        view.addView(bar);

        field = UiHelper.field(cx, "Name, phone number or email");
        fieldButton = UiHelper.iconButton(cx, "dialpad", "Show number pad", 0, UiHelper.DIM, this::fieldButtonTapped);
        LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(-1, -2);
        fieldParams.setMargins(dp(16), dp(4), dp(16), dp(8));
        view.addView(buildField(), fieldParams);

        error = UiHelper.text(cx, "", UiHelper.ERROR, false);
        You.size(error, 14);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(View.GONE);
        error.setPadding(dp(36), 0, dp(36), dp(8));
        view.addView(error, new LinearLayout.LayoutParams(-1, -2));

        chips = UiHelper.across(cx);
        chips.setPadding(dp(16), 0, dp(8), 0);
        chipScroller = new HorizontalScrollView(cx);
        chipScroller.setHorizontalScrollBarEnabled(false);
        chipScroller.setVisibility(View.GONE);
        chipScroller.addView(chips);
        view.addView(chipScroller, new LinearLayout.LayoutParams(-1, dp(48)));

        LinearLayout body = UiHelper.column(cx);
        body.setPadding(dp(16), dp(4), dp(16), dp(96)); // room for the floating button
        if (simRow.getVisibility() != View.GONE) {
            LinearLayout simCard = You.cards(UiHelper.column(cx, simRow));
            simCard.setPadding(0, 0, 0, dp(12));
            body.addView(simCard, new LinearLayout.LayoutParams(-1, -2));
        }
        groupRow = buildGroupRow();
        groupRow.setTag(groups);
        body.addView(groupRow, new LinearLayout.LayoutParams(-1, -2));
        contactsTitle = UiHelper.text(cx, "Contacts", UiHelper.PRIMARY, false);
        You.size(contactsTitle, 14);
        contactsTitle.setTypeface(You.medium());
        contactsTitle.setAccessibilityHeading(true);
        contactsTitle.setPadding(dp(20), dp(20), dp(20), dp(8));
        contactsTitle.setVisibility(View.GONE);
        body.addView(contactsTitle, new LinearLayout.LayoutParams(-1, -2));
        list = UiHelper.column(cx);
        body.addView(list, new LinearLayout.LayoutParams(-1, -2));

        ScrollView scroller = UiHelper.scroll(cx, body);
        scroller.setClipToPadding(false);
        FrameLayout frame = new FrameLayout(cx);
        frame.addView(scroller, new FrameLayout.LayoutParams(-1, -1));
        finishButton = You.efab(cx, finishLabel, finishLabel.equals("Add") ? "person-add" : finishLabel.equals("Send") ? "send" : "chat", host::finish);
        finishButton.setVisibility(View.GONE);
        FrameLayout.LayoutParams finishParams = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        finishParams.setMargins(0, 0, dp(16), dp(16));
        frame.addView(finishButton, finishParams);
        view.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1f));
        You.flat = true;
        You.small = true;
        showPicked();
    }

    /** The rounded To field: the word To, the text, and a button that clears it or switches the keyboard. */
    private View buildField() {
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        field.setContentDescription("To");
        field.setBackground(null);
        field.setPadding(0, 0, 0, 0);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            if (!picking) host.finish();
            else if (host.pickTyped()) showPicked();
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
                error.setVisibility(View.GONE);
                showFieldButton();
                showFinishButton();
                host.search(typed());
            }
        });
        LinearLayout pill = UiHelper.across(cx);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackground(You.round(cx, You.CARD, 28));
        pill.setPadding(dp(20), 0, dp(4), 0);
        TextView toWord = UiHelper.line(cx, "To", UiHelper.DIM, false);
        You.size(toWord, 16);
        toWord.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams toParams = new LinearLayout.LayoutParams(-2, -2);
        toParams.setMarginEnd(dp(16));
        pill.addView(toWord, toParams);
        pill.addView(field, new LinearLayout.LayoutParams(0, dp(56), 1f));
        pill.addView(fieldButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return pill;
    }

    private String typed() {
        return field.getText().toString().trim();
    }

    /** With text the field's button clears it, without text it switches between letters and the number pad. */
    private void showFieldButton() {
        boolean clear = field.length() > 0;
        UiHelper.swap(fieldButton, clear ? "close" : numberPad ? "keyboard" : "dialpad");
        fieldButton.setContentDescription(clear ? "Clear" : numberPad ? "Show keyboard" : "Show number pad");
    }

    private void fieldButtonTapped() {
        if (field.length() > 0) {
            field.setText("");
            return;
        }
        numberPad = !numberPad;
        field.setInputType(numberPad ? InputType.TYPE_CLASS_PHONE
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        field.setTypeface(UiHelper.font(false)); // a new input type resets the font
        field.requestFocus();
        cx.getSystemService(InputMethodManager.class).showSoftInput(field, 0);
        showFieldButton();
    }

    /** The Create group row: from then on a tap picks people. */
    private View buildGroupRow() {
        FrameLayout icon = new FrameLayout(cx);
        icon.setBackground(You.oval(You.PRI_C));
        icon.addView(UiHelper.glyphView(cx, "group", You.ON_PRI_C, 1), new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        LinearLayout row = row(icon, "Create group", null, null);
        row.setBackground(rowFace(true, true, false));
        row.setContentDescription("Create group");
        row.setOnClickListener(v -> {
            picking = true;
            title.setText("New group");
            showPicked();
            showContactRows();
        });
        return row;
    }

    /** Draws the chips of the picked people, and everything that depends on them. */
    void showPicked() {
        ArrayList<String> picked = host.picked();
        chips.removeAllViews();
        for (String number : picked) {
            View chip = buildChip(number);
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, dp(32));
            chipParams.setMarginEnd(dp(8));
            chips.addView(chip, chipParams);
            if (!chipsShown.contains(number)) Motion.pop(chip);
        }
        boolean added = picked.size() > chipsShown.size();
        chipsShown.clear();
        chipsShown.addAll(picked);
        chipScroller.setVisibility(picking && !picked.isEmpty() ? View.VISIBLE : View.GONE);
        if (added) chipScroller.post(() -> chipScroller.fullScroll(View.FOCUS_RIGHT));
        field.requestFocus(); // scrolling to the end of the chips moves the focus there
        showFinishButton();
    }

    /** A chip for one picked person: picture, name and a cross. A tap anywhere on it takes the person out. */
    private View buildChip(String number) {
        String name = host.name(number);
        LinearLayout chip = UiHelper.across(cx);
        chip.setGravity(Gravity.CENTER_VERTICAL);
        chip.setBackground(You.ripple(You.round(cx, You.SEC_C, 16), null));
        chip.setPadding(dp(4), 0, dp(8), 0);
        View face = host.avatar(number, name, 24);
        if (face instanceof TextView) You.size((TextView) face, 12);
        chip.addView(face, new LinearLayout.LayoutParams(dp(24), dp(24)));
        TextView label = UiHelper.line(cx, name, You.ON_SEC_C, false);
        You.size(label, 14);
        label.setTypeface(You.medium());
        label.setMaxWidth(dp(160));
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
        labelParams.setMargins(dp(8), 0, dp(6), 0);
        chip.addView(label, labelParams);
        chip.addView(UiHelper.glyphView(cx, "close", You.ON_SEC_C, 1), new LinearLayout.LayoutParams(dp(18), dp(18)));
        chip.setContentDescription("Remove " + name);
        chip.setOnClickListener(v -> {
            host.picked().remove(number);
            showPicked();
            showContactRows();
        });
        return chip;
    }

    private void showFinishButton() {
        Motion.showButton(finishButton, picking && (!host.picked().isEmpty() || !typed().isEmpty()));
    }

    /**
     * Shows the contacts that match.
     * @param found  the contacts, one entry per number
     * @param search the text they match
     */
    void showContacts(List<Contact> found, String search) {
        contacts = found;
        contactsFor = search;
        showContactRows();
    }

    /**
     * Shows a note instead of the contacts.
     * @param text        the note
     * @param askContacts true to offer the contacts permission
     */
    void showNote(String text, boolean askContacts) {
        contacts = new ArrayList<>();
        contactsFor = typed();
        list.removeAllViews();
        contactsTitle.setVisibility(View.GONE);
        showGroupRow();
        addTypedNumber();
        addNote(text);
        if (!askContacts) return;
        LinearLayout.LayoutParams allowParams = new LinearLayout.LayoutParams(-2, -2);
        allowParams.gravity = Gravity.CENTER_HORIZONTAL;
        list.addView(You.button(cx, "Allow contacts", null, UiHelper.RAISED, host::allowContacts), allowParams);
    }

    private void addNote(String text) {
        TextView note = UiHelper.text(cx, text, UiHelper.DIM, false);
        You.size(note, 14);
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(24), dp(32), dp(24), dp(16));
        list.addView(note, new LinearLayout.LayoutParams(-1, -2));
    }

    private void showGroupRow() {
        groupRow.setVisibility(Boolean.TRUE.equals(groupRow.getTag()) && !picking && typed().isEmpty() ? View.VISIBLE : View.GONE);
    }

    /**
     * Adds a row for a typed number that isn't saved as a contact.
     * @return true when there is one
     */
    private boolean addTypedNumber() {
        String number = contactsFor.isEmpty() ? null : Main.a4num(contactsFor);
        if (number == null || number.isEmpty()) return false;
        for (Contact contact : contacts) {
            if (number.indexOf('@') < 0 && PhoneNumberUtils.compare(contact.number, number)) return false; // with or without the country code
        }
        boolean mail = number.indexOf('@') > 0;
        String shown = mail ? number : You.phone(number);
        boolean chosen = host.picked().contains(number);
        LinearLayout row = row(chosen ? check() : host.avatar(number, "", 40), shown, mail ? "Email address" : "Not in your contacts", null);
        row.setBackground(rowFace(true, true, chosen));
        row.setContentDescription(shown);
        row.setOnClickListener(v -> tapped(number));
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return true;
    }

    /** Draws the contact rows: one row per contact, and the numbers under it when it has several and is open. */
    private void showContactRows() {
        list.removeAllViews();
        showGroupRow();
        boolean typedRow = addTypedNumber();
        contactsTitle.setVisibility(contactsFor.isEmpty() && !contacts.isEmpty() ? View.VISIBLE : View.GONE);
        if (contacts.isEmpty()) {
            if (!typedRow) addNote(contactsFor.isEmpty() ? "Contacts with a phone number show here" : "No contact matches \"" + contactsFor + "\"");
            return;
        }
        LinkedHashMap<String, List<Contact>> people = new LinkedHashMap<>();
        for (Contact contact : contacts) {
            List<Contact> numbers = people.computeIfAbsent(contact.id.isEmpty() ? "n:" + contact.number : contact.id, k -> new ArrayList<>());
            String digits = PhoneNumberUtils.normalizeNumber(contact.number);
            boolean repeat = false;
            for (Contact seen : numbers) repeat |= PhoneNumberUtils.normalizeNumber(seen.number).equals(digits);
            if (!repeat) numbers.add(contact);
        }
        ArrayList<LinearLayout> rows = new ArrayList<>();
        ArrayList<Boolean> chosenRows = new ArrayList<>();
        for (Map.Entry<String, List<Contact>> person : people.entrySet()) {
            List<Contact> numbers = person.getValue();
            Contact first = numbers.get(0);
            boolean several = numbers.size() > 1;
            boolean chosen = false;
            for (Contact contact : numbers) chosen |= isPicked(contact.number);
            View face = chosen ? check() : first.photo != null ? UiHelper.photo(cx, first.photo, 40) : host.avatar(first.number, first.name, 40);
            if (!several) {
                LinearLayout row = row(face, first.name, You.phone(first.number), label(first.kind));
                row.setContentDescription(first.name + ", " + first.kind + ", " + first.number + (chosen ? ", picked" : ""));
                row.setOnClickListener(v -> tapped(first.number));
                rows.add(row);
                chosenRows.add(chosen);
                continue;
            }
            boolean open = openContacts.contains(person.getKey());
            View arrow = UiHelper.glyphView(cx, "chevron-down", UiHelper.DIM, 1);
            arrow.setRotation(open ? 180f : 0f);
            LinearLayout row = row(face, first.name, numbers.size() + " numbers", arrow);
            row.setContentDescription(first.name + ", " + numbers.size() + " numbers, " + (open ? "hide" : "show") + " numbers");
            row.setOnClickListener(v -> {
                if (!openContacts.remove(person.getKey())) openContacts.add(person.getKey());
                showContactRows();
            });
            rows.add(row);
            chosenRows.add(chosen && !open);
            if (!open) continue;
            for (Contact contact : numbers) {
                boolean picked = isPicked(contact.number);
                View space = new View(cx);
                LinearLayout numberRow = row(picked ? check() : space, You.phone(contact.number), null, label(contact.kind));
                numberRow.setContentDescription(first.name + ", " + contact.kind + ", " + contact.number + (picked ? ", picked" : ""));
                numberRow.setOnClickListener(v -> tapped(contact.number));
                rows.add(numberRow);
                chosenRows.add(picked);
            }
        }
        for (int k = 0; k < rows.size(); k++) {
            rows.get(k).setBackground(rowFace(k == 0, k == rows.size() - 1, chosenRows.get(k)));
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
            rowParams.topMargin = k == 0 ? (typedRow ? dp(12) : 0) : dp(2);
            list.addView(rows.get(k), rowParams);
        }
    }

    private boolean isPicked(String number) {
        String clean = Main.a4num(number);
        return picking && clean != null && host.picked().contains(clean);
    }

    /** Opens the chat with a number, or picks it / takes it out again while picking several people. */
    private void tapped(String number) {
        String clean = Main.a4num(number);
        if (clean == null) {
            error.setText("This number can't be used: " + number);
            error.setVisibility(View.VISIBLE);
            return;
        }
        if (!picking) {
            host.openChat(clean);
            return;
        }
        if (!host.picked().remove(clean)) host.picked().add(clean);
        showPicked();
        if (field.length() > 0) field.setText(""); // this also reads the contacts again
        else showContactRows();
    }

    /** The check that takes the place of a picked person's picture. */
    private View check() {
        FrameLayout circle = new FrameLayout(cx);
        circle.setBackground(You.oval(UiHelper.PRIMARY));
        circle.addView(UiHelper.glyphView(cx, "done", You.ON_PRI, 1), new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        circle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return circle;
    }

    private View label(String text) {
        TextView label = UiHelper.line(cx, text, UiHelper.DIM, false);
        You.size(label, 12);
        return label;
    }

    /**
     * A list row: a 40dp picture, one or two lines of text, and something at the end.
     * @param lead  the picture
     * @param name  the first line
     * @param under the second line, or null
     * @param end   the view at the end, or null
     */
    private LinearLayout row(View lead, String name, String under, View end) {
        LinearLayout row = UiHelper.across(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(under == null ? 56 : 68));
        row.setPadding(dp(16), dp(8), dp(20), dp(8));
        row.addView(lead, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView first = UiHelper.line(cx, name, UiHelper.TEXT, false);
        You.size(first, 16);
        LinearLayout words = UiHelper.column(cx, first);
        if (under != null) {
            TextView second = UiHelper.line(cx, under, UiHelper.DIM, false);
            You.size(second, 14);
            second.setPadding(0, dp(2), 0, 0);
            words.addView(second);
        }
        LinearLayout.LayoutParams wordsParams = new LinearLayout.LayoutParams(0, -2, 1f);
        wordsParams.setMargins(dp(16), 0, dp(12), 0);
        row.addView(words, wordsParams);
        if (end != null) row.addView(end);
        return row;
    }

    /** The face of a row in a group of rows: big corners at the ends of the group, a tint while picked. */
    private android.graphics.drawable.Drawable rowFace(boolean first, boolean last, boolean chosen) {
        float top = dp(first || chosen ? 24 : 4), bottom = dp(last || chosen ? 24 : 4);
        GradientDrawable face = new GradientDrawable();
        face.setColor(chosen ? You.SEC_C : You.CARD);
        face.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
        return You.ripple(face, null);
    }

    private int dp(float v) {
        return You.dp(cx, v);
    }
}

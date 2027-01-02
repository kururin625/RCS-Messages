// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
// Messages (fork): questions about phone numbers that several screens and the RCS code ask.
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.provider.BlockedNumberContract;
import android.telephony.PhoneNumberUtils;
import android.telephony.TelephonyManager;

/** Messages (fork): tells if a number is blocked, and if two numbers are the same one. */
final class Numbers {
    private Numbers() {
    }

    /**
     * Tells if a number is on the phone's block list. Android checks the list for SMS and MMS, but not for RCS.
     * @param cx     any context
     * @param number the sender
     * @return true when it's blocked, false also when the list can't be read
     */
    static boolean blocked(Context cx, String number) {
        if (!number.startsWith("+")) return false;
        try {
            return BlockedNumberContract.isBlocked(cx, number);
        } catch (RuntimeException ex) { // not the default SMS app right now, or no block list for this user
            RcsClient.p("block list not read: " + ex);
            return false;
        }
    }

    /**
     * Tells if two numbers reach the same phone. A number without a country code counts as one from the SIM's country.
     * Numbers that only end the same are different ones.
     */
    static boolean same(Context cx, String one, String other) {
        if (one.equals(other)) return true;
        String country = cx.getSystemService(TelephonyManager.class).getSimCountryIso();
        return PhoneNumberUtils.areSamePhoneNumber(one, other, country == null ? "" : country.toUpperCase(java.util.Locale.ROOT));
    }
}

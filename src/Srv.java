// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import android.os.UserManager;
import android.telephony.ServiceState;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import java.util.ArrayList;
import java.util.List;

/**
 * Collects the telephony survey values (SIM, network, SMS state) for a subscription.
 */
final class Srv {
    static final int UNK = 0;
    private final Context ctx;
    private final int sid;
    private final SubscriptionManager sm;
    private final TelephonyManager tm;

    /**
     * Creates the survey for a subscription.
     * @param context the context
     * @param i       the subscription id
     */
    Srv(Context context, int i) {
        this.ctx = context;
        this.sid = i;
        this.tm = ((TelephonyManager) context.getSystemService(TelephonyManager.class)).createForSubscriptionId(i);
        this.sm = (SubscriptionManager) context.getSystemService(SubscriptionManager.class);
    }

    /**
     * Builds the survey message for this subscription.
     * @return the survey message
     */
    Pbw bld() {
        Pbw pbw = new Pbw();
        num(pbw, 1, ptyp());
        str(pbw, 2, gid());
        pbw.sub(3, tri(this.tm.getSimCountryIso(), this.tm.getSimOperator(), this.tm.getSimOperatorName()));
        pbw.sub(4, tri(this.tm.getNetworkCountryIso(), this.tm.getNetworkOperator(), this.tm.getNetworkOperatorName()));
        num(pbw, 5, this.tm.isNetworkRoaming() ? 2L : 1L);
        num(pbw, 6, anr());
        num(pbw, 7, smsc());
        num(pbw, 8, cnt(false));
        num(pbw, 9, cnt(true));
        num(pbw, 11, perm("android.permission.READ_PRIVILEGED_PHONE_STATE") ? 2L : 1L);
        num(pbw, 12, perm("android.permission.SEND_SMS_NO_CONFIRMATION") ? 2L : 1L);
        num(pbw, 13, this.tm.getSimState() != 5 ? 1L : 2L);
        num(pbw, 16, sst());
        if (emb()) {
            pbw.bit(21, true);
        }
        num(pbw, 25, this.tm.getSimCarrierId());
        return pbw;
    }

    /**
     * Builds the country message (network and SIM country iso).
     * @return the country message
     */
    Pbw cid() {
        Pbw pbw = new Pbw();
        pbw.str(1, Cid.nz(this.tm.getNetworkCountryIso()));
        pbw.str(2, Cid.nz(this.tm.getSimCountryIso()));
        return pbw;
    }

    /**
     * Builds a message for each mobile and wifi network.
     * @return the network messages
     */
    List<Pbw> net() {
        ArrayList<Pbw> o4 = new ArrayList<>();
        ConnectivityManager cm = this.ctx.getSystemService(ConnectivityManager.class);
        for (Network n4 : cm.getAllNetworks()) {
            NetworkCapabilities c4 = cm.getNetworkCapabilities(n4);
            if (c4 == null) {
                continue;
            }
            boolean ce = c4.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR);
            if (!ce && !c4.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                continue;
            }
            Pbw pbw = new Pbw();
            num(pbw, 1, ce ? 2L : 1L);
            num(pbw, 2, c4.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_SUSPENDED) ? 2L : 5L);
            num(pbw, 3, 1L);
            o4.add(pbw);
        }
        return o4;
    }

    /**
     * Reads the phone type.
     * @return the phone type, or 0 when it isn't 1 to 3
     */
    int ptyp() {
        int phoneType = this.tm.getPhoneType();
        if (phoneType < 1 || phoneType > 3) {
            return 0;
        }
        return phoneType;
    }

    /**
     * Reads the group id level 1.
     * @return the group id, or an empty string when the read gets refused
     */
    String gid() {
        try {
            return Cid.nz(this.tm.getGroupIdLevel1());
        } catch (SecurityException e) {
            RcsClient.p("survey: group id refused: " + e.getMessage());
            return "";
        }
    }

    /**
     * Reads the roaming state of the active network.
     * @return 0 w/ no active network, 2 when roaming, else 1
     */
    int anr() {
        NetworkInfo activeNetworkInfo = ((ConnectivityManager) this.ctx.getSystemService(ConnectivityManager.class)).getActiveNetworkInfo();
        if (activeNetworkInfo == null) {
            return 0;
        }
        return activeNetworkInfo.isRoaming() ? 2 : 1;
    }

    /**
     * Reads the SMS capability state.
     * @return 3 w/o the SMS perms, 4 when the user is restricted from SMS, 2 when the line can do SMS, else 1
     */
    int smsc() {
        if (!perm("android.permission.READ_SMS") || !perm("android.permission.SEND_SMS")) {
            return 3;
        }
        if (((UserManager) this.ctx.getSystemService(UserManager.class)).getUserRestrictions().getBoolean("no_sms")) {
            return 4;
        }
        return this.tm.isSmsCapable() ? 2 : 1;
    }

    /**
     * Reads a subscription count.
     * @param z true for the max slot count, false for the active count
     * @return the count, or 0 when the read gets refused
     */
    int cnt(boolean z) {
        SubscriptionManager subscriptionManager = this.sm;
        try {
            return z ? subscriptionManager.getActiveSubscriptionInfoCountMax() : subscriptionManager.getActiveSubscriptionInfoCount();
        } catch (SecurityException e) {
            RcsClient.p("survey: subscription count refused: " + e.getMessage());
            return 0;
        }
    }

    /**
     * Reads the service state.
     * @return the service state plus one, or 0 when it's unknown / the read gets refused
     */
    int sst() {
        ServiceState serviceState;
        int state;
        try {
            // Messages (fork): getServiceState(int) is Android 13+, older phones crashed here
            serviceState = android.os.Build.VERSION.SDK_INT >= 33 ? this.tm.getServiceState(0) : this.tm.getServiceState();
        } catch (SecurityException e) {
            RcsClient.p("survey: service state refused: " + e.getMessage());
            serviceState = null;
        }
        if (serviceState != null && (state = serviceState.getState()) >= 0 && state <= 3) {
            return state + 1;
        }
        return 0;
    }

    /**
     * Checks whether the subscription is an eSIM.
     * @return true when the subscription is embedded, false when it isn't / the read gets refused
     */
    boolean emb() {
        try {
            SubscriptionInfo activeSubscriptionInfo = this.sm.getActiveSubscriptionInfo(this.sid);
            if (activeSubscriptionInfo != null) {
                return activeSubscriptionInfo.isEmbedded();
            }
            return false;
        } catch (SecurityException e) {
            RcsClient.p("survey: subscription info refused: " + e.getMessage());
            return false;
        }
    }

    /**
     * Reads whether this is a managed profile.
     * @return 2 for a managed profile, else 1
     */
    int mgd() {
        return ((UserManager) this.ctx.getSystemService(UserManager.class)).isManagedProfile() ? 2 : 1;
    }

    /**
     * Checks a perm of the app.
     * @param str the perm name
     * @return true when the app has the perm
     */
    boolean perm(String str) {
        return this.ctx.checkSelfPermission(str) == 0;
    }

    /**
     * Builds a message of an iso country, an operator code, and an operator name.
     * @param str  the country iso
     * @param str2 the operator code
     * @param str3 the operator name
     * @return the message
     */
    static Pbw tri(String str, String str2, String str3) {
        Pbw pbw = new Pbw();
        str(pbw, 1, str);
        str(pbw, 2, str2);
        str(pbw, 3, str3);
        return pbw;
    }

    /**
     * Writes a varint field when the value isn't 0.
     * @param pbw the message
     * @param i   the field number
     * @param j   the value
     */
    static void num(Pbw pbw, int i, long j) {
        if (j != 0) {
            pbw.num(i, j);
        }
    }

    /**
     * Writes a string field when the value isn't empty.
     * @param pbw the message
     * @param i   the field number
     * @param str the value, or null
     */
    static void str(Pbw pbw, int i, String str) {
        if (str == null || str.isEmpty()) {
            return;
        }
        pbw.str(i, str);
    }
}

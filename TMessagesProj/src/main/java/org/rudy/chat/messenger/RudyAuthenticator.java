package org.rudy.chat.messenger;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Browser;
import android.text.TextUtils;

/**
 * Rudy Authenticator: Rudy's login codes arrive through a Telegram bot. The server answers auth.sendCode and
 * auth.resendCode with auth.sentCodeTypeFragmentSms whose url points at the bot in Telegram:
 * https://t.me/RudyAuth_Bot when the number is linked (the code is in the bot chat), or
 * https://t.me/RudyAuth_Bot?start=link when it is not linked yet. Any other url is a real Fragment url.
 */
public final class RudyAuthenticator {

    /** The bot's username, the only place it is spelled out on Android. */
    public static final String BOT_USERNAME = "RudyAuth_Bot";

    /** Rudy support: the direct messages of the Telegram channel @RudyMessenger. */
    public static final String SUPPORT_URL = "https://t.me/RudyMessenger?direct";

    private static final String TELEGRAM_HOST = "t.me";
    private static final String START_PARAMETER = "start";
    private static final String START_LINK = "link";

    /** Official Telegram apps, in the order they are tried. */
    private static final String[] TELEGRAM_PACKAGES = {
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.telegram.messenger.beta",
        "org.thunderdog.challegram"
    };

    private RudyAuthenticator() {
    }

    /** True when the url is the Rudy Authenticator bot in Telegram (https://t.me/BOT_USERNAME, any query). */
    public static boolean isBotUrl(String url) {
        final Uri uri = parse(url);
        if (uri == null) {
            return false;
        }
        final String scheme = uri.getScheme();
        if (scheme == null || !("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))) {
            return false;
        }
        if (!TELEGRAM_HOST.equalsIgnoreCase(uri.getHost())) {
            return false;
        }
        String path = uri.getPath();
        if (path == null) {
            return false;
        }
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path.equalsIgnoreCase("/" + BOT_USERNAME);
    }

    /** True when the url is the bot's "not linked yet" form (https://t.me/BOT_USERNAME?start=link). */
    public static boolean isActivationUrl(String url) {
        if (!isBotUrl(url)) {
            return false;
        }
        try {
            return START_LINK.equals(parse(url).getQueryParameter(START_PARAMETER));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Opens a t.me url in an official Telegram app, else in the browser. Rudy's own link handling treats t.me
     * links as Rudy links, so this never goes through it: every intent here is an external ACTION_VIEW.
     */
    public static void openInTelegram(Context context, String url) {
        if (context == null || TextUtils.isEmpty(url)) {
            return;
        }
        final Uri uri = Uri.parse(url);
        for (String packageName : TELEGRAM_PACKAGES) {
            try {
                final Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                intent.setPackage(packageName);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
                return;
            } catch (ActivityNotFoundException ignored) {
                // Not installed: try the next app.
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        try {
            final Intent intent = new Intent(Intent.ACTION_VIEW, uri);
            intent.addCategory(Intent.CATEGORY_BROWSABLE);
            intent.putExtra(Browser.EXTRA_APPLICATION_ID, context.getPackageName());
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private static Uri parse(String url) {
        if (TextUtils.isEmpty(url)) {
            return null;
        }
        try {
            return Uri.parse(url.trim());
        } catch (Exception e) {
            return null;
        }
    }
}

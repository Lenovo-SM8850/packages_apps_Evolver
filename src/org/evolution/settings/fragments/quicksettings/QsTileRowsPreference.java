/*
 * SPDX-License-Identifier: Apache-2.0
 */

package org.evolution.settings.fragments.quicksettings;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.AttributeSet;

import androidx.annotation.Nullable;

import org.evolution.settings.preferences.SystemSettingSeekBarPreference;
import org.evolution.settings.preferences.SystemSettingsStore;

/**
 * The rows of the Quick Settings grid. SystemUI records under {@code <key>_fit} how many rows fit
 * the panel, and that is the top of the slider and its default. At the top the grid fills the
 * height of the panel, which no value stands for; below it the grid keeps that many rows. SystemUI
 * fills the panel for a stored count at or above the fit as well, and the slider clears such a
 * count when it shows it at the top.
 */
public class QsTileRowsPreference extends SystemSettingSeekBarPreference {

    private static final String FIT_SUFFIX = "_fit";

    private final ContentResolver mResolver;
    /** The top while SystemUI has not measured the panel. */
    private final int mUnmeasuredTop;

    private final ContentObserver mFitObserver =
            new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange, @Nullable Uri uri) {
                    applyFit();
                }
            };

    public QsTileRowsPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        mResolver = context.getContentResolver();
        mUnmeasuredTop = getMax();
        setFitTop();
        setPreferenceDataStore(new SystemSettingsStore(mResolver) {
            @Override
            public void putInt(String name, int value) {
                if (value >= getMax()) {
                    Settings.System.putStringForUser(mResolver, name, null,
                            UserHandle.USER_CURRENT);
                } else {
                    super.putInt(name, value);
                }
            }
        });
    }

    @Override
    public void onAttached() {
        super.onAttached();
        // SystemUI measures the panel again when it shows a new style or size.
        mResolver.registerContentObserver(Settings.System.getUriFor(getKey() + FIT_SUFFIX),
                false, mFitObserver);
        applyFit();
    }

    @Override
    public void onDetached() {
        mResolver.unregisterContentObserver(mFitObserver);
        super.onDetached();
    }

    private void setFitTop() {
        final int fit = Settings.System.getIntForUser(mResolver, getKey() + FIT_SUFFIX, 0,
                UserHandle.USER_CURRENT);
        final int top = Math.max(getMin() + 1, fit > 0 ? fit : mUnmeasuredTop);
        setMax(top);
        setDefaultValue(top);
    }

    /** Takes the current fit as the top and moves the slider to the stored count. */
    private void applyFit() {
        setFitTop();
        final int top = getMax();
        if (getPersistedInt(0) >= top) {
            // Persisting the top skips a stored count equal to it, so clear it here.
            Settings.System.putStringForUser(mResolver, getKey(), null, UserHandle.USER_CURRENT);
        }
        setValue(getPersistedInt(top));
    }
}

package org.rudy.chat.ui.Cells;

import static org.rudy.chat.messenger.AndroidUtilities.dp;
import static org.rudy.chat.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.graphics.drawable.Drawable;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;

import org.rudy.chat.messenger.AndroidUtilities;
import org.rudy.chat.messenger.FileLog;
import org.rudy.chat.messenger.Emoji;
import org.rudy.chat.messenger.LocaleController;
import org.rudy.chat.messenger.NotificationCenter;
import org.rudy.chat.messenger.R;
import org.rudy.chat.messenger.Utilities;
import org.rudy.chat.tgnet.tl.TL_feed;
import org.rudy.chat.ui.ActionBar.Theme;
import org.rudy.chat.ui.ActionBar.ThemeBind;
import org.rudy.chat.ui.Components.RecyclerListView;
import org.rudy.chat.ui.Components.ScaleStateListAnimator;
import org.rudy.chat.ui.Components.CubicBezierInterpolator;
import org.rudy.chat.ui.Components.AnimatedEmojiDrawable;
import org.rudy.chat.ui.Components.UItem;
import org.rudy.chat.ui.Components.UniversalAdapter;
import org.rudy.chat.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;
import java.util.HashSet;

/** Wrapping interest chips; selection snapshots keep adapter diffing deterministic. [NEWS-PROMPT] The card's look is FeedPromptCell's. */
public class FeedCategoriesCell extends FeedPromptCell {

    public FeedCategoriesCell(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider) {
        super(context, currentAccount, resourcesProvider);
        title.setText(getString(R.string.NewsInterests));
    }

    private ArrayList<TL_feed.InterestCategory> boundCategories;

    private void bind(Model model) {
        if (boundCategories != null && boundCategories.equals(model.categories)) {
            for (int i = 0; i < model.categories.size(); i++) {
                Chip chip = chips.get(i);
                int id = model.categories.get(i).id;
                chip.setChecked(model.selected.contains(id), true);
                chip.setOnClickListener(v -> model.onSelect.run(id));
            }
            return;
        }
        boundCategories = new ArrayList<>(model.categories);
        clearChipsAndButtons();
        for (TL_feed.InterestCategory category : model.categories) {
            Chip chip = new Chip(getContext());
            chip.setTextSize(13);
            chip.setTypeface(AndroidUtilities.bold());
            chip.setIncludeFontPadding(false);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setText(category.title);
            chip.setPadding(dp(8), 0, dp(11), 0);
            Drawable icon = null;
            if (category.emoji_document_id != 0) {
                chip.animatedEmoji = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(chip, dp(19));
                chip.animatedEmoji.setCurrentAccount(currentAccount);
                chip.animatedEmoji.set(category.emoji_document_id, false);
                icon = chip.animatedEmoji;
            } else if (category.emoji != null) {
                icon = Emoji.getEmojiDrawable(category.emoji);
                if (icon == null) icon = Emoji.getEmojiDrawable(category.emoji.replace("\uFE0F", ""));
                if (icon == null) chip.setText(category.emoji + " " + category.title);
            }
            if (icon != null) {
                icon.setBounds(0, 0, dp(19), dp(19));
                chip.setCompoundDrawablesRelative(icon, null, null, null);
                chip.setCompoundDrawablePadding(dp(5));
            }
            chip.setChecked(model.selected.contains(category.id), false);
            ScaleStateListAnimator.apply(chip);
            chip.setContentDescription(category.title);
            chip.setOnClickListener(v -> model.onSelect.run(category.id));
            chips.add(chip);
            addView(chip);
        }
    }

    private static class Model {
        final ArrayList<TL_feed.InterestCategory> categories;
        final HashSet<Integer> selected;
        final Utilities.Callback<Integer> onSelect;
        Model(ArrayList<TL_feed.InterestCategory> categories, HashSet<Integer> selected, Utilities.Callback<Integer> onSelect) {
            this.categories = new ArrayList<>(categories);
            this.selected = new HashSet<>(selected);
            this.onSelect = onSelect;
        }
    }

    public static class Factory extends UItem.UItemFactory<FeedCategoriesCell> {
        static { setup(new Factory()); }
        @Override
        public FeedCategoriesCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new FeedCategoriesCell(context, currentAccount, resourcesProvider);
        }
        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((FeedCategoriesCell) view).bind((Model) item.object);
        }
        public static UItem of(ArrayList<TL_feed.InterestCategory> categories, HashSet<Integer> selected, Utilities.Callback<Integer> onSelect) {
            UItem item = UItem.ofFactory(Factory.class);
            item.object = new Model(categories, selected, onSelect);
            return item;
        }
        @Override
        public boolean isClickable() { return false; }
        @Override
        public boolean equals(UItem a, UItem b) { return true; }
        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            Model x = (Model) a.object, y = (Model) b.object;
            return x.categories.equals(y.categories) && x.selected.equals(y.selected);
        }
    }
}

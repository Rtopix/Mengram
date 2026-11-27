package org.telegram.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MengramCustomization;
import org.telegram.messenger.MengramDesign;
import org.telegram.messenger.MengramProxyEngine;
import org.telegram.messenger.MengramProxyService;
import org.telegram.messenger.MengramWssDomains;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.ZalgoFilter;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ScrollSlidingTextTabStrip;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

public class MengramSettingsActivity extends BaseFragment {

    private RecyclerListView listView;
    private ListAdapter listAdapter;
    private ScrollSlidingTextTabStrip tabs;

    private int currentTab = 0;
    private final static int TAB_PROXY = 0;
    private final static int TAB_CUSTOM = 1;
    private final static int TAB_FILTERS = 2;

    private int wssProxyRow;
    private int wssProxyInfoRow;
    private int wssAutoRestartRow;
    private int wssTimeoutRow;
    private int wssTlsRow;
    private int wssDomainRow;
    private int wssAutoRestartInfoRow;
    private int autoProxyRow;
    private int autoProxyInfoRow;
    private int headerRow;
    private int dynamicColorsRow;
    private int accentRow;
    private int ghostOnlineRow;
    private int ghostTypingRow;
    private int hideTypingRow;
    private int exactNumbersRow;
    private int customInfoRow;
    private int zalgoFilterRow;
    private int zalgoFilterInfoRow;
    private int rowCount;

    @Override
    public boolean onFragmentCreate() {
        updateRows();
        ZalgoFilter.loadSettings();
        return super.onFragmentCreate();
    }

    private void updateRows() {
        rowCount = 0;
        wssProxyRow = -1;
        wssProxyInfoRow = -1;
        wssAutoRestartRow = -1;
        wssTimeoutRow = -1;
        wssTlsRow = -1;
        wssDomainRow = -1;
        wssAutoRestartInfoRow = -1;
        autoProxyRow = -1;
        autoProxyInfoRow = -1;
        headerRow = -1;
        dynamicColorsRow = -1;
        accentRow = -1;
        ghostOnlineRow = -1;
        ghostTypingRow = -1;
        hideTypingRow = -1;
        exactNumbersRow = -1;
        customInfoRow = -1;
        zalgoFilterRow = -1;
        zalgoFilterInfoRow = -1;

        headerRow = rowCount++;
        if (currentTab == TAB_PROXY) {
            wssProxyRow = rowCount++;
            wssProxyInfoRow = rowCount++;
            wssAutoRestartRow = rowCount++;
            wssTimeoutRow = rowCount++;
            wssTlsRow = rowCount++;
            wssDomainRow = rowCount++;
            wssAutoRestartInfoRow = rowCount++;
            autoProxyRow = rowCount++;
            autoProxyInfoRow = rowCount++;
        } else if (currentTab == TAB_CUSTOM) {
            dynamicColorsRow = rowCount++;
            accentRow = rowCount++;
            ghostOnlineRow = rowCount++;
            ghostTypingRow = rowCount++;
            hideTypingRow = rowCount++;
            exactNumbersRow = rowCount++;
            customInfoRow = rowCount++;
        } else if (currentTab == TAB_FILTERS) {
            zalgoFilterRow = rowCount++;
            zalgoFilterInfoRow = rowCount++;
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle("Mengram Settings");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        fragmentView = container;

        tabs = new ScrollSlidingTextTabStrip(context, getResourceProvider());
        tabs.addTextTab(TAB_PROXY, "Обход");
        tabs.addTextTab(TAB_CUSTOM, "Кастомизация");
        tabs.addTextTab(TAB_FILTERS, "Фильтры");
        tabs.setDelegate(new ScrollSlidingTextTabStrip.ScrollSlidingTabStripDelegate() {
            @Override
            public void onPageSelected(int id, boolean forward) {
                currentTab = id;
                updateRows();
                listAdapter.notifyDataSetChanged();
            }

            @Override
            public void onPageScrolled(float progress) {
            }
        });
        container.addView(tabs, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));

        MengramDesign.applyAccent();

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        listView.setClipToPadding(false);
        listView.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10), AndroidUtilities.dp(16));
        listView.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(Rect outRect, View view, RecyclerView parent, RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(view);
                if (position == headerRow) {
                    outRect.top = AndroidUtilities.dp(6);
                    outRect.bottom = AndroidUtilities.dp(4);
                } else {
                    outRect.top = AndroidUtilities.dp(2);
                    outRect.bottom = AndroidUtilities.dp(2);
                }
            }
        });

        listView.setOnItemClickListener((view, position, x, y) -> {
            if (position == wssProxyRow) {
                boolean newState = !MengramProxyService.isWssEnabled();
                MengramProxyService.setWssEnabled(newState);

                if (newState) {
                    MengramProxyService.startIfNeeded(getParentActivity());
                } else {
                    MengramProxyService.stop(getParentActivity());
                    disableProxyInTelegram();
                }

                listAdapter.notifyItemChanged(wssProxyRow);
            } else if (position == autoProxyRow) {
                boolean enabled = !MengramProxyEngine.isMTProtoEnabled();
                MengramProxyEngine.toggleMTProto(enabled);
                listAdapter.notifyItemChanged(autoProxyRow);
            } else if (position == wssAutoRestartRow) {
                boolean enabled = !MengramProxyService.isAutoRestartEnabled();
                MengramProxyService.setAutoRestartEnabled(enabled);
                listAdapter.notifyItemChanged(wssAutoRestartRow);
            } else if (position == wssTimeoutRow) {
                AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
                builder.setTitle("Таймаут переподключения (сек)");

                final android.widget.EditText input = new android.widget.EditText(getParentActivity());
                input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
                input.setText(String.valueOf(MengramProxyService.getWatchdogTimeout()));
                input.setSelection(input.getText().length());
                FrameLayout inputContainer = new FrameLayout(getParentActivity());
                int pad = AndroidUtilities.dp(24);
                inputContainer.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                inputContainer.setPadding(pad, 0, pad, 0);
                builder.setView(inputContainer);

                builder.setPositiveButton("OK", (dialog, which) -> {
                    try {
                        int val = Integer.parseInt(input.getText().toString().trim());
                        if (val < 1) val = 1;
                        if (val > 60) val = 60;
                        MengramProxyService.setWatchdogTimeout(val);
                        listAdapter.notifyItemChanged(wssTimeoutRow);
                        listAdapter.notifyItemChanged(wssAutoRestartInfoRow);
                    } catch (NumberFormatException ignored) {}
                });
                builder.setNegativeButton("Отмена", null);
                showDialog(builder.create());
            } else if (position == wssTlsRow) {
                MengramWssDomains.setTlsEnabled(!MengramWssDomains.isTlsEnabled());
                listAdapter.notifyItemChanged(wssTlsRow);
                restartWss();
            } else if (position == wssDomainRow) {
                showDomainDialog();
            } else if (position == dynamicColorsRow) {
                MengramDesign.setDynamic(!MengramDesign.isDynamic());
                MengramDesign.applyAccent();
                listAdapter.notifyDataSetChanged();
            } else if (position == accentRow) {
                showAccentDialog();
            } else if (position == ghostOnlineRow) {
                MengramCustomization.setGhostOnline(!MengramCustomization.isGhostOnline());
                listAdapter.notifyItemChanged(ghostOnlineRow);
            } else if (position == ghostTypingRow) {
                MengramCustomization.setGhostTyping(!MengramCustomization.isGhostTyping());
                listAdapter.notifyItemChanged(ghostTypingRow);
            } else if (position == hideTypingRow) {
                MengramCustomization.setHideTyping(!MengramCustomization.isHideTyping());
                listAdapter.notifyItemChanged(hideTypingRow);
            } else if (position == exactNumbersRow) {
                MengramCustomization.setExactNumbers(!MengramCustomization.isExactNumbers());
                listAdapter.notifyItemChanged(exactNumbersRow);
            } else if (position == zalgoFilterRow) {
                boolean enabled = !ZalgoFilter.isEnabled();
                ZalgoFilter.setEnabled(enabled);
                listAdapter.notifyItemChanged(zalgoFilterRow);
            }
        });

        container.addView(listView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        container.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        return fragmentView;
    }

    private void showAccentDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle("Акцентный цвет");
        builder.setItems(MengramDesign.ACCENT_NAMES, (dialog, which) -> {
            MengramDesign.setAccentIndex(which);
            MengramDesign.setDynamic(false);
            MengramDesign.applyAccent();
            listAdapter.notifyDataSetChanged();
        });
        builder.setNegativeButton("Отмена", null);
        showDialog(builder.create());
    }

    /** Движок читает маршруты только при старте, поэтому после смены настроек его надо перезапустить. */
    private void restartWss() {
        if (!MengramProxyService.isWssEnabled()) {
            return;
        }
        MengramProxyService.stop(getParentActivity());
        AndroidUtilities.runOnUIThread(() -> MengramProxyService.startIfNeeded(getParentActivity()), 700);
    }

    private void showDomainDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle("Свой домен Cloudflare");
        builder.setMessage("Введите домен, который работает в вашей сети. Пустое поле — автоматический список.");

        final android.widget.EditText input = new android.widget.EditText(getParentActivity());
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(MengramWssDomains.getCustomDomain());
        input.setHint("example.com");
        input.setSelection(input.getText().length());
        FrameLayout inputContainer = new FrameLayout(getParentActivity());
        int pad = AndroidUtilities.dp(24);
        inputContainer.addView(input, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        inputContainer.setPadding(pad, 0, pad, 0);
        builder.setView(inputContainer);

        builder.setPositiveButton("Сохранить", (dialog, which) -> {
            MengramWssDomains.setCustomDomain(input.getText().toString());
            listAdapter.notifyItemChanged(wssDomainRow);
            restartWss();
        });
        builder.setNegativeButton("Отмена", null);
        showDialog(builder.create());
    }

    private void disableProxyInTelegram() {
        try {
            SharedPreferences mainPrefs = org.telegram.messenger.MessagesController.getGlobalMainSettings();
            mainPrefs.edit()
                    .putBoolean("proxy_enabled", false)
                    .remove("proxy_ip")
                    .remove("proxy_port")
                    .remove("proxy_user")
                    .remove("proxy_pass")
                    .remove("proxy_secret")
                    .remove("proxy_type")
                    .commit();

            NotificationCenter.getGlobalInstance()
                    .postNotificationName(NotificationCenter.proxySettingsChanged);
        } catch (Exception e) {
            FileLog.e(e);
        }
        ConnectionsManager.setProxySettings(false, null);
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private Context mContext;
        public ListAdapter(Context context) { mContext = context; }

        @Override
        public int getItemCount() { return rowCount; }

        @Override
        public int getItemViewType(int position) {
            if (position == headerRow) return 3;
            if (position == wssProxyRow || position == wssAutoRestartRow || position == autoProxyRow
                    || position == wssTlsRow || position == dynamicColorsRow
                    || position == ghostOnlineRow || position == ghostTypingRow
                    || position == hideTypingRow || position == exactNumbersRow
                    || position == zalgoFilterRow) return 0;
            if (position == wssTimeoutRow || position == wssDomainRow || position == accentRow) return 1;
            if (position == wssProxyInfoRow || position == wssAutoRestartInfoRow || position == autoProxyInfoRow
                    || position == customInfoRow || position == zalgoFilterInfoRow) return 2;
            return 1;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            if (viewType == 3) {
                android.widget.TextView header = new android.widget.TextView(mContext);
                header.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 13);
                header.setTypeface(AndroidUtilities.bold());
                header.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
                header.setTextColor(MengramDesign.getAccentColor());
                header.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                return new RecyclerListView.Holder(header);
            }
            if (viewType == 0) {
                view = new TextCheckCell(mContext);
            } else if (viewType == 1) {
                view = new TextSettingsCell(mContext);
            } else {
                view = new TextInfoPrivacyCell(mContext);
            }
            view.setBackground(cardBackground());
            return new RecyclerListView.Holder(view);
        }

        private GradientDrawable cardBackground() {
            GradientDrawable drawable = new GradientDrawable();
            drawable.setColor(MengramDesign.getCardColor());
            drawable.setCornerRadius(AndroidUtilities.dp(18));
            return drawable;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            int type = holder.getItemViewType();
            if (type == 3) {
                android.widget.TextView header = (android.widget.TextView) holder.itemView;
                if (currentTab == TAB_PROXY) {
                    header.setText("Обход блокировок");
                } else if (currentTab == TAB_CUSTOM) {
                    header.setText("Внешний вид и поведение");
                } else {
                    header.setText("Очистка текста");
                }
                header.setTextColor(MengramDesign.getAccentColor());
                return;
            }
            if (type == 0) {
                TextCheckCell cell = (TextCheckCell) holder.itemView;
                if (position == wssProxyRow) {
                    cell.setTextAndCheck("WSS-прокси (CloudFlare)", MengramProxyService.isWssEnabled(), true);
                } else if (position == wssAutoRestartRow) {
                    cell.setTextAndCheck("Авто-перезапуск WSS", MengramProxyService.isAutoRestartEnabled(), true);
                } else if (position == wssTlsRow) {
                    cell.setTextAndCheck("TLS-туннель (443)", MengramWssDomains.isTlsEnabled(), true);
                } else if (position == dynamicColorsRow) {
                    cell.setTextAndCheck("Динамические цвета (Material You)", MengramDesign.isDynamic(), true);
                } else if (position == autoProxyRow) {
                    cell.setTextAndCheck("Авто-подбор прокси", MengramProxyEngine.isMTProtoEnabled(), true);
                } else if (position == ghostOnlineRow) {
                    cell.setTextAndCheck("Призрак: скрыть «в сети»", MengramCustomization.isGhostOnline(), true);
                } else if (position == ghostTypingRow) {
                    cell.setTextAndCheck("Призрак: скрыть «печатает»", MengramCustomization.isGhostTyping(), true);
                } else if (position == hideTypingRow) {
                    cell.setTextAndCheck("Не показывать чужое «печатает»", MengramCustomization.isHideTyping(), true);
                } else if (position == exactNumbersRow) {
                    cell.setTextAndCheck("Точные числа вместо 12.3K", MengramCustomization.isExactNumbers(), true);
                } else if (position == zalgoFilterRow) {
                    cell.setTextAndCheck("Zalgo фильтр", ZalgoFilter.isEnabled(), true);
                }
            } else if (type == 1) {
                TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                if (position == wssTimeoutRow) {
                    cell.setTextAndValue("Таймаут переподключения", MengramProxyService.getWatchdogTimeout() + " сек", true);
                } else if (position == wssDomainRow) {
                    String custom = MengramWssDomains.getCustomDomain();
                    cell.setTextAndValue("Домен Cloudflare", custom.isEmpty() ? "авто" : custom, true);
                } else if (position == accentRow) {
                    cell.setTextAndValue("Акцентный цвет", MengramDesign.getAccentName(), true);
                }
            } else if (type == 2) {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                if (position == wssProxyInfoRow) {
                    cell.setText("Защищённый туннель через Cloudflare для обхода блокировок. Движок сам выбирает рабочий маршрут и домен, поднимается после перезагрузки и при смене сети.");
                } else if (position == wssAutoRestartInfoRow) {
                    cell.setText("Перезапускает движок, если локальный порт закрыт или соединение зависает дольше указанного времени.");
                } else if (position == autoProxyInfoRow) {
                    cell.setText("Автоматический поиск и подключение рабочих MTProto прокси.");
                } else if (position == customInfoRow) {
                    cell.setText("Клиентские настройки Mengram: работают локально и не требуют серверной поддержки. Режим «призрак» может скрывать вас от собеседников, но не от администрации Telegram.");
                } else if (position == zalgoFilterInfoRow) {
                    cell.setText("Удаляет из сообщений символы, которые визуально растягивают текст вверх и вниз.");
                }
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int position = holder.getAdapterPosition();
            return position == wssProxyRow || position == wssAutoRestartRow || position == wssTimeoutRow
                    || position == wssTlsRow || position == wssDomainRow
                    || position == dynamicColorsRow || position == accentRow
                    || position == autoProxyRow || position == ghostOnlineRow || position == ghostTypingRow
                    || position == hideTypingRow || position == exactNumbersRow || position == zalgoFilterRow;
        }
    }
}

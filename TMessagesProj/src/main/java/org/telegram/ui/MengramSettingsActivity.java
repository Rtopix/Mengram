package org.telegram.ui;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MengramCustomization;
import org.telegram.messenger.MengramProxyEngine;
import org.telegram.messenger.MengramProxyService;
import org.telegram.messenger.MengramWssDomains;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ScrollSlidingTextTabStrip;

/**
 * Настройки Mengram. Оформление — обычный Telegram: штатные ячейки, серый фон,
 * синие заголовки секций, без карточек и перекрашенных акцентов.
 */
public class MengramSettingsActivity extends BaseFragment {

    private RecyclerListView listView;
    private ListAdapter listAdapter;
    private ScrollSlidingTextTabStrip tabs;

    private int currentTab = 0;
    private static final int TAB_PROXY = 0;
    private static final int TAB_CUSTOM = 1;

    private int proxyHeaderRow;
    private int wssProxyRow;
    private int wssStatusRow;
    private int proxyInfoRow;
    private int tunnelHeaderRow;
    private int wssAutoRestartRow;
    private int wssTimeoutRow;
    private int wssTlsRow;
    private int wssDomainRow;
    private int tunnelInfoRow;
    private int fallbackHeaderRow;
    private int autoProxyRow;
    private int autoProxyInfoRow;

    private int privacyHeaderRow;
    private int ghostOnlineRow;
    private int ghostTypingRow;
    private int hideTypingRow;
    private int messagesHeaderRow;
    private int exactNumbersRow;
    private int customShadowRow;

    private int shadowRow;
    private int rowCount;

    private final Handler statusHandler = new Handler(Looper.getMainLooper());
    private String lastStatusText = "";
    private final Runnable statusTicker = new Runnable() {
        @Override
        public void run() {
            String current = MengramProxyService.getStatus();
            if (listAdapter != null && wssStatusRow >= 0 && !current.equals(lastStatusText)) {
                lastStatusText = current;
                listAdapter.notifyItemChanged(wssStatusRow);
            }
            statusHandler.postDelayed(this, 1000);
        }
    };

    @Override
    public boolean onFragmentCreate() {
        updateRows();
        return super.onFragmentCreate();
    }

    @Override
    public void onResume() {
        super.onResume();
        statusHandler.removeCallbacks(statusTicker);
        statusHandler.postDelayed(statusTicker, 1000);
    }

    @Override
    public void onPause() {
        super.onPause();
        statusHandler.removeCallbacks(statusTicker);
    }

    @Override
    public void onFragmentDestroy() {
        statusHandler.removeCallbacks(statusTicker);
        super.onFragmentDestroy();
    }

    private void updateRows() {
        rowCount = 0;
        proxyHeaderRow = -1;
        wssProxyRow = -1;
        wssStatusRow = -1;
        proxyInfoRow = -1;
        tunnelHeaderRow = -1;
        wssAutoRestartRow = -1;
        wssTimeoutRow = -1;
        wssTlsRow = -1;
        wssDomainRow = -1;
        tunnelInfoRow = -1;
        fallbackHeaderRow = -1;
        autoProxyRow = -1;
        autoProxyInfoRow = -1;
        privacyHeaderRow = -1;
        ghostOnlineRow = -1;
        ghostTypingRow = -1;
        hideTypingRow = -1;
        messagesHeaderRow = -1;
        exactNumbersRow = -1;
        customShadowRow = -1;
        shadowRow = -1;

        if (currentTab == TAB_PROXY) {
            proxyHeaderRow = rowCount++;
            wssProxyRow = rowCount++;
            wssStatusRow = rowCount++;
            proxyInfoRow = rowCount++;
            tunnelHeaderRow = rowCount++;
            wssAutoRestartRow = rowCount++;
            wssTimeoutRow = rowCount++;
            wssTlsRow = rowCount++;
            wssDomainRow = rowCount++;
            tunnelInfoRow = rowCount++;
            fallbackHeaderRow = rowCount++;
            autoProxyRow = rowCount++;
            autoProxyInfoRow = rowCount++;
        } else {
            privacyHeaderRow = rowCount++;
            ghostOnlineRow = rowCount++;
            ghostTypingRow = rowCount++;
            hideTypingRow = rowCount++;
            shadowRow = rowCount++;
            messagesHeaderRow = rowCount++;
            exactNumbersRow = rowCount++;
            customShadowRow = rowCount++;
        }
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle("Mengram");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = container;

        tabs = new ScrollSlidingTextTabStrip(context, getResourceProvider());
        tabs.addTextTab(TAB_PROXY, "Обход");
        tabs.addTextTab(TAB_CUSTOM, "Кастомизация");
        tabs.setDelegate(new ScrollSlidingTextTabStrip.ScrollSlidingTabStripDelegate() {
            @Override
            public void onPageSelected(int id, boolean forward) {
                if (currentTab == id) {
                    return;
                }
                currentTab = id;
                // Смена набора строк откладывается на следующий кадр: колбэк таба приходит
                // посреди анимации индикатора, и notifyDataSetChanged внутри неё роняет список.
                AndroidUtilities.runOnUIThread(() -> {
                    if (isFinished || listAdapter == null) {
                        return;
                    }
                    updateRows();
                    listAdapter.notifyDataSetChanged();
                });
            }

            @Override
            public void onPageScrolled(float progress) {
            }
        });
        container.addView(tabs, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));

        listView = new RecyclerListView(context);
        // Штатное оформление списка настроек: серый фон и секции со скруглениями.
        // Без этого ячейки прозрачные и экран выглядит просто чёрным.
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setItemAnimator(null);
        listView.setLayoutAnimation(null);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false) {
            @Override
            public boolean supportsPredictiveItemAnimations() {
                return false;
            }
        });
        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);
        listView.setClipToPadding(false);
        container.addView(listView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position, x, y) -> {
            if (position == wssProxyRow) {
                boolean enable = !MengramProxyService.isWssEnabled();
                MengramProxyService.setWssEnabled(enable);
                if (enable) {
                    // Прокси прописываем сразу, движок догонит: иначе в списке прокси пусто.
                    MengramProxyService.applyLocalProxyEnabled(true);
                    MengramProxyService.startIfNeeded(getParentActivity());
                } else {
                    MengramProxyService.stop(getParentActivity());
                    MengramProxyService.applyLocalProxyEnabled(false);
                }
                listAdapter.notifyItemChanged(wssProxyRow);
                listAdapter.notifyItemChanged(wssStatusRow);
            } else if (position == autoProxyRow) {
                MengramProxyEngine.toggleMTProto(!MengramProxyEngine.isMTProtoEnabled());
                listAdapter.notifyItemChanged(autoProxyRow);
            } else if (position == wssAutoRestartRow) {
                MengramProxyService.setAutoRestartEnabled(!MengramProxyService.isAutoRestartEnabled());
                listAdapter.notifyItemChanged(wssAutoRestartRow);
            } else if (position == wssTimeoutRow) {
                showTimeoutDialog();
            } else if (position == wssTlsRow) {
                MengramWssDomains.setTlsEnabled(!MengramWssDomains.isTlsEnabled());
                listAdapter.notifyItemChanged(wssTlsRow);
                restartWss();
            } else if (position == wssDomainRow) {
                showDomainDialog();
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
            }
        });

        return fragmentView;
    }

    /** Голый EditText рисует чёрный текст без темы — задаём цвета и фон как в диалогах Telegram. */
    private EditText createDialogInput(Context context) {
        EditText input = new EditText(context);
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        input.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        input.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        input.setBackground(Theme.createEditTextDrawable(context, true));
        return input;
    }

    private void showTimeoutDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle("Таймаут перезапуска");

        final EditText input = createDialogInput(getParentActivity());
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
                int value = Integer.parseInt(input.getText().toString().trim());
                value = Math.max(1, Math.min(60, value));
                MengramProxyService.setWatchdogTimeout(value);
                listAdapter.notifyItemChanged(wssTimeoutRow);
            } catch (NumberFormatException ignored) {
            }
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
        builder.setTitle("Домен Cloudflare");

        final EditText input = createDialogInput(getParentActivity());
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

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context mContext;

        ListAdapter(Context context) {
            mContext = context;
        }

        @Override
        public int getItemCount() {
            return rowCount;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == proxyHeaderRow || position == tunnelHeaderRow
                    || position == fallbackHeaderRow || position == privacyHeaderRow
                    || position == messagesHeaderRow) return 3;
            if (position == shadowRow || position == customShadowRow) return 4;
            if (position == proxyInfoRow || position == tunnelInfoRow
                    || position == autoProxyInfoRow) return 2;
            if (position == wssTimeoutRow || position == wssDomainRow || position == wssStatusRow) return 1;
            return 0;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case 2:
                    view = new TextInfoPrivacyCell(mContext);
                    break;
                case 3:
                    view = new HeaderCell(mContext);
                    break;
                case 4:
                    view = new ShadowSectionCell(mContext);
                    break;
                case 1:
                    view = new TextSettingsCell(mContext);
                    break;
                case 0:
                default:
                    view = new TextCheckCell(mContext);
                    break;
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            switch (holder.getItemViewType()) {
                case 3: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == proxyHeaderRow) {
                        cell.setText("Обход блокировок");
                    } else if (position == tunnelHeaderRow) {
                        cell.setText("Туннель");
                    } else if (position == fallbackHeaderRow) {
                        cell.setText("Запасной вариант");
                    } else if (position == privacyHeaderRow) {
                        cell.setText("Приватность");
                    } else if (position == messagesHeaderRow) {
                        cell.setText("Сообщения");
                    }
                    break;
                }
                case 2: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == proxyInfoRow) {
                        cell.setText("Туннель через Cloudflare вместо прямого подключения к Telegram. Движок сам выбирает рабочую точку входа.");
                    } else if (position == tunnelInfoRow) {
                        cell.setText("Перезапуск срабатывает, если туннель завис дольше таймаута. TLS отправляет трафик по порту 443.");
                    } else if (position == autoProxyInfoRow) {
                        cell.setText("Публичные прокси из открытых списков на случай, когда туннель недоступен.");
                    }
                    break;
                }
                case 1: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == wssStatusRow) {
                        cell.setTextAndValue("Состояние", MengramProxyService.getStatus(), false);
                    } else if (position == wssTimeoutRow) {
                        cell.setTextAndValue("Таймаут перезапуска", MengramProxyService.getWatchdogTimeout() + " сек", true);
                    } else if (position == wssDomainRow) {
                        String custom = MengramWssDomains.getCustomDomain();
                        cell.setTextAndValue("Домен", custom.isEmpty() ? "автоматически" : custom, true);
                    }
                    break;
                }
                case 0:
                default: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == wssProxyRow) {
                        cell.setTextAndCheck("WSS-прокси", MengramProxyService.isWssEnabled(), true);
                    } else if (position == wssAutoRestartRow) {
                        cell.setTextAndCheck("Автоматический перезапуск", MengramProxyService.isAutoRestartEnabled(), true);
                    } else if (position == wssTlsRow) {
                        cell.setTextAndCheck("TLS-туннель", MengramWssDomains.isTlsEnabled(), true);
                    } else if (position == autoProxyRow) {
                        cell.setTextAndCheck("Подбор MTProto-прокси", MengramProxyEngine.isMTProtoEnabled(), true);
                    } else if (position == ghostOnlineRow) {
                        cell.setTextAndCheck("Скрывать статус в сети", MengramCustomization.isGhostOnline(), true);
                    } else if (position == ghostTypingRow) {
                        cell.setTextAndCheck("Скрывать статус печати", MengramCustomization.isGhostTyping(), true);
                    } else if (position == hideTypingRow) {
                        cell.setTextAndCheck("Не показывать чужой статус печати", MengramCustomization.isHideTyping(), true);
                    } else if (position == exactNumbersRow) {
                        cell.setTextAndCheck("Точные числа вместо 12.3K", MengramCustomization.isExactNumbers(), true);
                    }
                    break;
                }
            }
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int position = holder.getAdapterPosition();
            return position == wssProxyRow || position == wssAutoRestartRow || position == wssTimeoutRow
                    || position == wssTlsRow || position == wssDomainRow || position == wssStatusRow
                    || position == autoProxyRow || position == ghostOnlineRow || position == ghostTypingRow
                    || position == hideTypingRow || position == exactNumbersRow;
        }
    }
}

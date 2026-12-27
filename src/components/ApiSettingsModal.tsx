import React, { useEffect, useState } from 'react';
import {
  X,
  Plus,
  Trash2,
  Eye,
  EyeOff,
  CheckCircle2,
  AlertTriangle,
  XCircle,
  Clock,
  ShieldCheck,
  RefreshCw,
  KeyRound,
} from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type {
  ApiKeyItem,
  ApiPoolSettings,
  KeySelectionMode,
} from '../types/subtitle';
import { parseBulkKeys, testApiKey } from '../services/apiKeyPool';

interface ApiSettingsModalProps {
  open: boolean;
  apiKeys: ApiKeyItem[];
  poolSettings: ApiPoolSettings;
  onClose: () => void;
  onApiKeysChange: (keys: ApiKeyItem[]) => void;
  onPoolSettingsChange: (settings: ApiPoolSettings) => void;
  onNotify: (msg: string, tone?: 'info' | 'success' | 'error') => void;
}

function maskKey(key: string): string {
  if (key.length <= 10) return '••••••••';
  return `${key.slice(0, 6)}••••••${key.slice(-4)}`;
}

export const ApiSettingsModal: React.FC<ApiSettingsModalProps> = ({
  open,
  apiKeys,
  poolSettings,
  onClose,
  onApiKeysChange,
  onPoolSettingsChange,
  onNotify,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const [addMode, setAddMode] = useState<'single' | 'bulk'>('single');
  const [singleLabel, setSingleLabel] = useState('');
  const [singleKey, setSingleKey] = useState('');
  const [bulkText, setBulkText] = useState('');
  const [revealedIds, setRevealedIds] = useState<Record<string, boolean>>({});
  const [testingIds, setTestingIds] = useState<Record<string, boolean>>({});
  const [latencies, setLatencies] = useState<Record<string, number>>({});
  const [isTestingAll, setIsTestingAll] = useState(false);
  const [nowTick, setNowTick] = useState(() => Date.now());

  // ESC to close
  useEffect(() => {
    if (!open) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [open, onClose]);

  // Tick every second while modal is open for cooldown countdowns
  useEffect(() => {
    if (!open) return;
    const id = window.setInterval(() => setNowTick(Date.now()), 1000);
    return () => window.clearInterval(id);
  }, [open]);

  if (!open) return null;

  const handleAddSingle = (e: React.FormEvent) => {
    e.preventDefault();
    const cleanedKey = singleKey.trim();
    if (!cleanedKey) return;
    if (apiKeys.some((k) => k.key === cleanedKey)) {
      onNotify(
        isFa ? 'این کلید قبلاً اضافه شده است' : 'This key is already in your pool',
        'error'
      );
      return;
    }
    const item: ApiKeyItem = {
      id: `key_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`,
      label:
        singleLabel.trim() ||
        (isFa ? `کلید ${apiKeys.length + 1}` : `Key ${apiKeys.length + 1}`),
      key: cleanedKey,
      enabled: true,
      status: 'idle',
      cooldownUntil: null,
      usageCount: 0,
      lastUsedAt: null,
      lastError: null,
    };
    onApiKeysChange([...apiKeys, item]);
    setSingleLabel('');
    setSingleKey('');
    onNotify(isFa ? 'کلید API اضافه شد' : 'API key added', 'success');
  };

  const handleAddBulk = () => {
    if (!bulkText.trim()) return;
    const added = parseBulkKeys(bulkText, apiKeys);
    if (added.length === 0) {
      onNotify(
        isFa ? 'کلید جدیدی یافت نشد' : 'No new unique keys found',
        'info'
      );
      return;
    }
    onApiKeysChange([...apiKeys, ...added]);
    setBulkText('');
    onNotify(
      isFa
        ? `${added.length} کلید جدید اضافه شد`
        : `Added ${added.length} new key${added.length > 1 ? 's' : ''}`,
      'success'
    );
  };

  const handleToggleEnabled = (id: string) => {
    onApiKeysChange(
      apiKeys.map((k) => (k.id === id ? { ...k, enabled: !k.enabled } : k))
    );
  };

  const handleDelete = (id: string) => {
    onApiKeysChange(apiKeys.filter((k) => k.id !== id));
  };

  const handleTestOne = async (item: ApiKeyItem) => {
    setTestingIds((prev) => ({ ...prev, [item.id]: true }));
    try {
      const res = await testApiKey(item.key);
      setLatencies((prev) => ({ ...prev, [item.id]: res.latencyMs }));
      const nextKeys = apiKeys.map((k): ApiKeyItem => {
        if (k.id !== item.id) return k;
        if (res.ok) {
          return {
            ...k,
            status: 'healthy',
            cooldownUntil: null,
            lastError: null,
          };
        }
        if (res.status === 429) {
          return {
            ...k,
            status: 'rate_limited',
            cooldownUntil:
              Date.now() + (poolSettings.cooldownSeconds || 60) * 1000,
            lastError: res.error || 'Rate limited (429)',
          };
        }
        if (res.status === 401 || res.status === 403) {
          return {
            ...k,
            status: 'invalid',
            lastError: res.error || `Invalid key (${res.status})`,
          };
        }
        return {
          ...k,
          lastError: res.error || `HTTP ${res.status}`,
        };
      });
      onApiKeysChange(nextKeys);
    } finally {
      setTestingIds((prev) => ({ ...prev, [item.id]: false }));
    }
  };

  const handleTestAll = async () => {
    if (apiKeys.length === 0) return;
    setIsTestingAll(true);
    try {
      let latestKeys = [...apiKeys];
      for (const item of latestKeys) {
        if (!item.enabled) continue;
        setTestingIds((prev) => ({ ...prev, [item.id]: true }));
        const res = await testApiKey(item.key);
        setLatencies((prev) => ({ ...prev, [item.id]: res.latencyMs }));
        latestKeys = latestKeys.map((k): ApiKeyItem => {
          if (k.id !== item.id) return k;
          if (res.ok) {
            return {
              ...k,
              status: 'healthy',
              cooldownUntil: null,
              lastError: null,
            };
          }
          if (res.status === 429) {
            return {
              ...k,
              status: 'rate_limited',
              cooldownUntil:
                Date.now() + (poolSettings.cooldownSeconds || 60) * 1000,
              lastError: res.error || 'Rate limited (429)',
            };
          }
          if (res.status === 401 || res.status === 403) {
            return {
              ...k,
              status: 'invalid',
              lastError: res.error || `Invalid key (${res.status})`,
            };
          }
          return { ...k, lastError: res.error || `HTTP ${res.status}` };
        });
        onApiKeysChange(latestKeys);
        setTestingIds((prev) => ({ ...prev, [item.id]: false }));
      }
      onNotify(
        isFa ? 'بررسی همه کلیدها انجام شد' : 'Finished testing all enabled keys',
        'info'
      );
    } finally {
      setIsTestingAll(false);
    }
  };

  const renderStatus = (item: ApiKeyItem) => {
    const remainingSec =
      item.cooldownUntil && item.cooldownUntil > nowTick
        ? Math.ceil((item.cooldownUntil - nowTick) / 1000)
        : 0;

    if (item.status === 'rate_limited' && remainingSec > 0) {
      return (
        <span className="inline-flex items-center gap-1 text-xs font-medium text-[var(--warning)] tabular-nums">
          <Clock className="w-3.5 h-3.5" />
          <span>
            {isFa ? `محدودیت (${remainingSec}ث)` : `Cooldown (${remainingSec}s)`}
          </span>
        </span>
      );
    }

    if (item.status === 'healthy') {
      return (
        <span className="inline-flex items-center gap-1 text-xs font-medium text-[var(--success)] tabular-nums">
          <CheckCircle2 className="w-3.5 h-3.5" />
          <span>
            {isFa ? 'سالم' : 'Healthy'}
            {latencies[item.id] ? ` · ${latencies[item.id]}ms` : ''}
          </span>
        </span>
      );
    }

    if (item.status === 'invalid') {
      return (
        <span className="inline-flex items-center gap-1 text-xs font-medium text-[var(--danger)]">
          <XCircle className="w-3.5 h-3.5" />
          <span>{isFa ? 'نامعتبر' : 'Invalid'}</span>
        </span>
      );
    }

    if (item.status === 'rate_limited') {
      return (
        <span className="inline-flex items-center gap-1 text-xs font-medium text-[var(--warning)]">
          <AlertTriangle className="w-3.5 h-3.5" />
          <span>{isFa ? 'آماده تلاش مجدد' : 'Ready to retry'}</span>
        </span>
      );
    }

    return (
      <span className="text-xs text-[var(--text-muted)]">
        {isFa ? 'تست نشده' : 'Idle'}
      </span>
    );
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-xs animate-fade-in"
      onClick={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
      role="dialog"
      aria-modal="true"
      aria-labelledby="api-settings-title"
    >
      <div className="w-full max-w-2xl max-h-[88dvh] flex flex-col rounded-2xl bg-[var(--bg-surface)] border border-[var(--border-strong)] shadow-2xl overflow-hidden animate-scale-in">
        {/* Modal Header */}
        <div className="shrink-0 px-5 py-4 border-b border-[var(--border-subtle)] flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <div className="w-8 h-8 rounded-lg bg-[var(--accent-soft)] text-[var(--accent)] flex items-center justify-center">
              <KeyRound className="w-4 h-4" />
            </div>
            <div>
              <h2
                id="api-settings-title"
                className="text-sm font-semibold text-[var(--text-primary)]"
              >
                {isFa ? 'مدیریت کلیدهای Gemini API' : 'Gemini API Key Pool'}
              </h2>
              <p className="text-xs text-[var(--text-secondary)]">
                {isFa
                  ? 'جایگزینی خودکار هنگام محدودیت و چرخش هوشمند کلیدها'
                  : 'Automatic fallback on rate limits and round-robin rotation'}
              </p>
            </div>
          </div>

          <button
            type="button"
            onClick={onClose}
            aria-label={isFa ? 'بستن' : 'Close'}
            className="w-8 h-8 rounded-lg flex items-center justify-center text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer transition-[background-color,color] duration-150"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        {/* Scrollable Body */}
        <div className="flex-1 overflow-y-auto divide-y divide-[var(--border-subtle)]">
          {/* Routing Strategy */}
          <div className="p-5 space-y-3">
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
              <div className="space-y-0.5">
                <span className="block text-xs font-semibold text-[var(--text-primary)]">
                  {isFa ? 'استراتژی مسیریابی کلیدها' : 'Routing Strategy'}
                </span>
                <p className="text-xs text-[var(--text-secondary)]">
                  {poolSettings.mode === 'fallback'
                    ? isFa
                      ? 'ابتدا از اولین کلید استفاده می‌کند و هنگام خطا یا محدودیت خودکار سراغ کلید بعدی می‌رود.'
                      : 'Uses keys in order and automatically falls back to the next key on 429 or errors.'
                    : isFa
                      ? 'درخواست‌ها را به‌صورت چرخشی بین کلیدهای فعال پخش می‌کند و در صورت خطا جایگزین می‌شود.'
                      : 'Rotates across enabled keys evenly per request with automatic fallback on failure.'}
                </p>
              </div>

              <div className="inline-flex bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)] shrink-0 self-start">
                {(
                  [
                    { id: 'fallback', fa: 'جایگزینی ترتیبی', en: 'Sequential Fallback' },
                    { id: 'round-robin', fa: 'چرخشی (Round-Robin)', en: 'Round-Robin' },
                  ] as Array<{ id: KeySelectionMode; fa: string; en: string }>
                ).map((opt) => (
                  <button
                    key={opt.id}
                    type="button"
                    onClick={() =>
                      onPoolSettingsChange({ ...poolSettings, mode: opt.id })
                    }
                    aria-pressed={poolSettings.mode === opt.id}
                    className={`px-3 py-1.5 rounded-md text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                      poolSettings.mode === opt.id
                        ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                        : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                    }`}
                  >
                    {isFa ? opt.fa : opt.en}
                  </button>
                ))}
              </div>
            </div>

            <div className="flex items-center justify-between gap-3 pt-1">
              <label className="text-xs text-[var(--text-secondary)]">
                {isFa
                  ? 'زمان انتظار کلید پس از محدودیت (ثانیه)'
                  : 'Rate-limit cooldown duration (seconds)'}
              </label>
              <input
                type="number"
                dir="ltr"
                min={10}
                max={600}
                step={5}
                value={poolSettings.cooldownSeconds}
                onChange={(e) =>
                  onPoolSettingsChange({
                    ...poolSettings,
                    cooldownSeconds: Math.max(
                      10,
                      Math.min(600, parseInt(e.target.value, 10) || 60)
                    ),
                  })
                }
                className="w-24 h-8 px-2.5 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs tabular-nums text-[var(--text-primary)] text-center"
              />
            </div>
          </div>

          {/* Add Key Section (Single / Bulk) */}
          <div className="p-5 space-y-3">
            <div className="flex items-center justify-between gap-2">
              <span className="text-xs font-semibold text-[var(--text-primary)]">
                {isFa ? 'افزودن کلید جدید' : 'Add API Keys'}
              </span>
              <div className="inline-flex bg-[var(--bg-elevated)] p-0.5 rounded-lg border border-[var(--border-subtle)]">
                <button
                  type="button"
                  onClick={() => setAddMode('single')}
                  aria-pressed={addMode === 'single'}
                  className={`px-2.5 py-1 rounded-md text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                    addMode === 'single'
                      ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                      : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                  }`}
                >
                  {isFa ? 'تکی' : 'Single'}
                </button>
                <button
                  type="button"
                  onClick={() => setAddMode('bulk')}
                  aria-pressed={addMode === 'bulk'}
                  className={`px-2.5 py-1 rounded-md text-xs font-medium cursor-pointer transition-[background-color,color] duration-150 ${
                    addMode === 'bulk'
                      ? 'bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-2xs'
                      : 'text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
                  }`}
                >
                  {isFa ? 'افزودن گروهی' : 'Bulk Add'}
                </button>
              </div>
            </div>

            {addMode === 'single' ? (
              <form
                onSubmit={handleAddSingle}
                className="flex flex-col sm:flex-row gap-2"
              >
                <input
                  type="text"
                  value={singleLabel}
                  onChange={(e) => setSingleLabel(e.target.value)}
                  placeholder={isFa ? 'نام (اختیاری)' : 'Label (optional)'}
                  className="sm:w-36 h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)]"
                />
                <input
                  type="password"
                  dir="ltr"
                  value={singleKey}
                  onChange={(e) => setSingleKey(e.target.value)}
                  placeholder="AIzaSy..."
                  className="flex-1 min-w-0 h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs font-mono text-[var(--text-primary)]"
                />
                <button
                  type="submit"
                  disabled={!singleKey.trim()}
                  className="h-9 px-4 rounded-lg text-xs font-semibold bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white disabled:opacity-45 flex items-center justify-center gap-1.5 cursor-pointer shrink-0 transition-[background-color] duration-150"
                >
                  <Plus className="w-3.5 h-3.5" />
                  <span>{isFa ? 'افزودن' : 'Add Key'}</span>
                </button>
              </form>
            ) : (
              <div className="space-y-2">
                <textarea
                  dir="ltr"
                  rows={4}
                  value={bulkText}
                  onChange={(e) => setBulkText(e.target.value)}
                  placeholder={
                    'Primary: AIzaSy...\nBackup: AIzaSy...\nAIzaSy...'
                  }
                  className="w-full p-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs font-mono text-[var(--text-primary)] resize-y"
                />
                <div className="flex items-center justify-between gap-2">
                  <span className="text-xs text-[var(--text-muted)]">
                    {isFa
                      ? 'هر خط یک کلید (یا با فرمت نام: کلید)'
                      : 'One key per line, or Label: AIza...'}
                  </span>
                  <button
                    type="button"
                    onClick={handleAddBulk}
                    disabled={!bulkText.trim()}
                    className="h-8 px-3.5 rounded-lg text-xs font-semibold bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white disabled:opacity-45 cursor-pointer transition-[background-color] duration-150"
                  >
                    {isFa ? 'وارد کردن کلیدها' : 'Import Keys'}
                  </button>
                </div>
              </div>
            )}
          </div>

          {/* Key Pool List */}
          <div className="p-5 space-y-3">
            <div className="flex items-center justify-between">
              <span className="text-xs font-semibold text-[var(--text-primary)]">
                {isFa ? 'لیست کلیدهای شما' : 'Configured Keys'}
              </span>
              <span className="text-xs tabular-nums text-[var(--text-muted)]">
                {apiKeys.length} {isFa ? 'کلید' : 'keys'}
              </span>
            </div>

            {apiKeys.length === 0 ? (
              <div className="py-8 text-center text-xs text-[var(--text-muted)]">
                {isFa
                  ? 'هنوز هیچ کلیدی ثبت نشده است. کلید خود را از Google AI Studio دریافت و وارد کنید.'
                  : 'No API keys added yet. Paste your Gemini API key above to get started.'}
              </div>
            ) : (
              <div className="divide-y divide-[var(--border-subtle)] border border-[var(--border-subtle)] rounded-xl overflow-hidden">
                {apiKeys.map((item) => {
                  const isRevealed = Boolean(revealedIds[item.id]);
                  const isTesting = Boolean(testingIds[item.id]);
                  return (
                    <div
                      key={item.id}
                      className={`p-3 flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 bg-[var(--bg-elevated)]/40 ${
                        !item.enabled ? 'opacity-55' : ''
                      }`}
                    >
                      <div className="min-w-0 space-y-1">
                        <div className="flex items-center gap-2 flex-wrap">
                          <span className="text-xs font-semibold text-[var(--text-primary)]">
                            {item.label}
                          </span>
                          {renderStatus(item)}
                          <span className="text-xs tabular-nums text-[var(--text-muted)]">
                            · {item.usageCount}{' '}
                            {isFa ? 'مصرف' : 'uses'}
                          </span>
                        </div>
                        <div className="flex items-center gap-1.5">
                          <code
                            dir="ltr"
                            className="text-xs font-mono text-[var(--text-secondary)] truncate max-w-[260px]"
                          >
                            {isRevealed ? item.key : maskKey(item.key)}
                          </code>
                          <button
                            type="button"
                            onClick={() =>
                              setRevealedIds((prev) => ({
                                ...prev,
                                [item.id]: !prev[item.id],
                              }))
                            }
                            aria-label={isRevealed ? 'Hide key' : 'Show key'}
                            className="text-[var(--text-muted)] hover:text-[var(--text-primary)] cursor-pointer p-0.5"
                          >
                            {isRevealed ? (
                              <EyeOff className="w-3.5 h-3.5" />
                            ) : (
                              <Eye className="w-3.5 h-3.5" />
                            )}
                          </button>
                        </div>
                        {item.lastError && (
                          <p className="text-xs text-[var(--danger)] truncate max-w-[360px]">
                            {item.lastError}
                          </p>
                        )}
                      </div>

                      <div className="flex items-center gap-1.5 shrink-0">
                        <button
                          type="button"
                          onClick={() => handleToggleEnabled(item.id)}
                          className={`h-7 px-2.5 rounded-md text-xs font-medium border cursor-pointer transition-[background-color,color] duration-150 ${
                            item.enabled
                              ? 'bg-[var(--bg-surface)] border-[var(--border-subtle)] text-[var(--text-primary)]'
                              : 'bg-transparent border-[var(--border-subtle)] text-[var(--text-muted)]'
                          }`}
                        >
                          {item.enabled
                            ? isFa
                              ? 'فعال'
                              : 'On'
                            : isFa
                              ? 'غیرفعال'
                              : 'Off'}
                        </button>

                        <button
                          type="button"
                          onClick={() => handleTestOne(item)}
                          disabled={isTesting}
                          className="h-7 px-2.5 rounded-md text-xs font-medium bg-[var(--bg-surface)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] flex items-center gap-1 cursor-pointer disabled:opacity-50"
                        >
                          <RefreshCw
                            className={`w-3 h-3 ${isTesting ? 'animate-spin text-[var(--accent)]' : ''}`}
                          />
                          <span>{isFa ? 'تست' : 'Test'}</span>
                        </button>

                        <button
                          type="button"
                          onClick={() => handleDelete(item.id)}
                          aria-label={isFa ? 'حذف کلید' : 'Delete key'}
                          className="w-7 h-7 rounded-md flex items-center justify-center text-[var(--text-muted)] hover:text-[var(--danger)] hover:bg-[var(--danger)]/10 cursor-pointer"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>

        {/* Footer */}
        <div className="shrink-0 px-5 py-3.5 border-t border-[var(--border-subtle)] bg-[var(--bg-canvas)]/50 flex flex-col sm:flex-row sm:items-center justify-between gap-3">
          <div className="flex items-center gap-2 text-xs text-[var(--text-secondary)]">
            <ShieldCheck className="w-4 h-4 text-[var(--success)] shrink-0" />
            <span>
              {isFa
                ? 'کلیدها فقط در مرورگر شما ذخیره می‌شوند و هرگز روی سرور نگهداری نمی‌شوند.'
                : 'Keys are stored only in your browser and never saved on the server.'}
            </span>
          </div>

          <button
            type="button"
            onClick={handleTestAll}
            disabled={isTestingAll || apiKeys.length === 0}
            className="h-8 px-3.5 rounded-lg text-xs font-semibold bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-strong)] disabled:opacity-45 flex items-center justify-center gap-1.5 cursor-pointer shrink-0 transition-[background-color] duration-150"
          >
            <RefreshCw
              className={`w-3.5 h-3.5 ${isTestingAll ? 'animate-spin text-[var(--accent)]' : ''}`}
            />
            <span>{isFa ? 'تست همه کلیدها' : 'Test All Keys'}</span>
          </button>
        </div>
      </div>
    </div>
  );
};

import React, { useState, useMemo, memo } from 'react';
import {
  Search,
  Plus,
  Trash2,
  Scissors,
  Merge,
  Rows3,
  X,
  Minus,
  History,
} from 'lucide-react';
import { useI18n } from '../i18n/LanguageContext';
import type { SubtitleCue, WordToken } from '../types/subtitle';
import type { CachedSubtitleEntry } from '../services/subtitleCache';
import { buildCuesFromWords, detectTextDirection } from '../services/geminiService';

interface SubtitleEditorPanelProps {
  cues: SubtitleCue[];
  currentTime: number;
  maxWordsPerLine: number;
  activeCacheEntry: CachedSubtitleEntry | null;
  hasVideo: boolean;
  onCuesChange: (cues: SubtitleCue[]) => void;
  onSeekTo: (time: number) => void;
  onClearCache: () => void;
}

function formatShortTime(sec: number): string {
  const safe = Math.max(0, Number.isFinite(sec) ? sec : 0);
  const mins = Math.floor(safe / 60);
  const rem = (safe % 60).toFixed(2).padStart(5, '0');
  return `${String(mins).padStart(2, '0')}:${rem}`;
}

function makeId(prefix: string): string {
  return `${prefix}_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
}

const SubtitleEditorPanelInner: React.FC<SubtitleEditorPanelProps> = ({
  cues,
  currentTime,
  maxWordsPerLine,
  activeCacheEntry,
  hasVideo,
  onCuesChange,
  onSeekTo,
  onClearCache,
}) => {
  const { lang } = useI18n();
  const isFa = lang === 'fa';

  const [selected, setSelected] = useState<{
    cueId: string;
    wordId: string;
  } | null>(null);
  const [showFindReplace, setShowFindReplace] = useState(false);
  const [findQuery, setFindQuery] = useState('');
  const [replaceText, setReplaceText] = useState('');

  const activeCueId = useMemo(() => {
    const match = cues.find(
      (c) => currentTime >= c.start && currentTime <= c.end
    );
    return match?.id ?? null;
  }, [cues, currentTime]);

  const recalcCueBounds = (cue: SubtitleCue): SubtitleCue => {
    if (cue.words.length === 0) return cue;
    const start = cue.words[0].start;
    const end = cue.words[cue.words.length - 1].end;
    const text = cue.words.map((w) => w.word).join(' ');
    return {
      ...cue,
      start,
      end: Math.max(start + 0.08, end),
      direction: detectTextDirection(text),
    };
  };

  const handleWordUpdate = (
    cueId: string,
    wordId: string,
    patch: Partial<WordToken>
  ) => {
    const next = cues.map((cue) => {
      if (cue.id !== cueId) return cue;
      const updatedWords = cue.words.map((w) => {
        if (w.id !== wordId) return w;
        const start = Math.max(0, patch.start !== undefined ? patch.start : w.start);
        const rawEnd = patch.end !== undefined ? patch.end : w.end;
        const end = Math.max(start + 0.05, rawEnd);
        return {
          ...w,
          ...patch,
          start: Number(start.toFixed(2)),
          end: Number(end.toFixed(2)),
        };
      });
      return recalcCueBounds({ ...cue, words: updatedWords });
    });
    onCuesChange(next);
  };

  const handleAddWordAfter = (cueId: string, wordId: string) => {
    let createdWordId = '';
    const next = cues.map((cue) => {
      if (cue.id !== cueId) return cue;
      const idx = cue.words.findIndex((w) => w.id === wordId);
      if (idx === -1) return cue;
      const cur = cue.words[idx];
      const nextW = cue.words[idx + 1];
      const newStart = cur.end;
      const newEnd =
        nextW && nextW.start > newStart + 0.1
          ? Math.min(nextW.start, newStart + 0.35)
          : newStart + 0.35;
      createdWordId = makeId('w');
      const inserted: WordToken = {
        id: createdWordId,
        word: isFa ? 'کلمه' : 'word',
        start: Number(newStart.toFixed(2)),
        end: Number(newEnd.toFixed(2)),
      };
      const updatedWords = [
        ...cue.words.slice(0, idx + 1),
        inserted,
        ...cue.words.slice(idx + 1),
      ];
      return recalcCueBounds({ ...cue, words: updatedWords });
    });
    onCuesChange(next);
    if (createdWordId) {
      setSelected({ cueId, wordId: createdWordId });
    }
  };

  const handleDeleteWord = (cueId: string, wordId: string) => {
    const next: SubtitleCue[] = [];
    for (const cue of cues) {
      if (cue.id !== cueId) {
        next.push(cue);
        continue;
      }
      const remaining = cue.words.filter((w) => w.id !== wordId);
      if (remaining.length > 0) {
        next.push(recalcCueBounds({ ...cue, words: remaining }));
      }
    }
    setSelected(null);
    onCuesChange(next);
  };

  const handleSplitAtWord = (cueId: string, wordId: string) => {
    const next: SubtitleCue[] = [];
    for (const cue of cues) {
      if (cue.id !== cueId) {
        next.push(cue);
        continue;
      }
      const idx = cue.words.findIndex((w) => w.id === wordId);
      if (idx <= 0) {
        next.push(cue);
        continue;
      }
      const firstWords = cue.words.slice(0, idx);
      const secondWords = cue.words.slice(idx);
      next.push(recalcCueBounds({ ...cue, words: firstWords }));
      const newCueId = makeId('cue');
      next.push(
        recalcCueBounds({
          id: newCueId,
          words: secondWords,
          start: secondWords[0].start,
          end: secondWords[secondWords.length - 1].end,
        })
      );
      setSelected({ cueId: newCueId, wordId });
    }
    onCuesChange(next);
  };

  const handleMergeWithNext = (cueIndex: number) => {
    if (cueIndex < 0 || cueIndex >= cues.length - 1) return;
    const current = cues[cueIndex];
    const following = cues[cueIndex + 1];
    const merged = recalcCueBounds({
      ...current,
      words: [...current.words, ...following.words],
    });
    const next = [
      ...cues.slice(0, cueIndex),
      merged,
      ...cues.slice(cueIndex + 2),
    ];
    onCuesChange(next);
  };

  const handleDeleteCue = (cueId: string) => {
    if (selected?.cueId === cueId) setSelected(null);
    onCuesChange(cues.filter((c) => c.id !== cueId));
  };

  const handleAddCue = () => {
    const lastEnd = cues.length > 0 ? cues[cues.length - 1].end : currentTime;
    const start = Number((lastEnd + 0.1).toFixed(2));
    const end = Number((start + 1.2).toFixed(2));
    const w1Id = makeId('w');
    const cueId = makeId('cue');
    const newCue: SubtitleCue = {
      id: cueId,
      start,
      end,
      direction: isFa ? 'rtl' : 'ltr',
      words: [
        {
          id: w1Id,
          word: isFa ? 'زیرنویس' : 'Subtitle',
          start,
          end: Number((start + 0.6).toFixed(2)),
        },
        {
          id: makeId('w'),
          word: isFa ? 'جدید' : 'text',
          start: Number((start + 0.6).toFixed(2)),
          end,
        },
      ],
    };
    onCuesChange([...cues, newCue]);
    setSelected({ cueId, wordId: w1Id });
    onSeekTo(start);
  };

  const handleRegroupLines = () => {
    const allWords = cues.flatMap((c) => c.words);
    if (allWords.length === 0) return;
    const rebuilt = buildCuesFromWords(allWords, maxWordsPerLine);
    setSelected(null);
    onCuesChange(rebuilt);
  };

  const handleReplaceAll = () => {
    if (!findQuery) return;
    const next = cues.map((cue) => {
      const updatedWords = cue.words.map((w) => ({
        ...w,
        word: w.word.split(findQuery).join(replaceText),
      }));
      return recalcCueBounds({ ...cue, words: updatedWords });
    });
    onCuesChange(next);
  };

  return (
    <div className="flex flex-col h-full">
      {/* Sticky Top Action Bar */}
      <div className="shrink-0 p-3 border-b border-[var(--border-subtle)] space-y-2.5 bg-[var(--bg-surface)]">
        <div className="flex items-center justify-between gap-1.5">
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={() => setShowFindReplace((v) => !v)}
              aria-pressed={showFindReplace}
              className={`h-8 px-2.5 rounded-lg flex items-center gap-1.5 text-xs font-medium border cursor-pointer transition-[background-color,border-color,color] duration-150 ${
                showFindReplace
                  ? 'bg-[var(--accent-soft)] border-[var(--accent)]/40 text-[var(--accent)]'
                  : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border-[var(--border-subtle)] text-[var(--text-secondary)] hover:text-[var(--text-primary)]'
              }`}
            >
              <Search className="w-3.5 h-3.5" />
              <span>{isFa ? 'جستجو' : 'Find'}</span>
            </button>

            <button
              type="button"
              onClick={handleRegroupLines}
              disabled={cues.length === 0}
              title={
                isFa
                  ? `چینش مجدد خطوط (${maxWordsPerLine} کلمه در خط)`
                  : `Re-group lines (${maxWordsPerLine} words/line)`
              }
              className="h-8 px-2.5 rounded-lg flex items-center gap-1.5 text-xs font-medium bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] border border-[var(--border-subtle)] text-[var(--text-secondary)] hover:text-[var(--text-primary)] disabled:opacity-40 cursor-pointer transition-[background-color,color] duration-150"
            >
              <Rows3 className="w-3.5 h-3.5" />
              <span>{isFa ? 'چینش خطوط' : 'Re-group'}</span>
            </button>
          </div>

          <button
            type="button"
            onClick={handleAddCue}
            className="h-8 px-2.5 rounded-lg flex items-center gap-1 text-xs font-semibold bg-[var(--accent)] hover:bg-[var(--accent-hover)] text-white cursor-pointer transition-[background-color] duration-150"
          >
            <Plus className="w-3.5 h-3.5" />
            <span>{isFa ? 'خط جدید' : 'Add Cue'}</span>
          </button>
        </div>

        {/* Collapsible Find & Replace Bar */}
        {showFindReplace && (
          <div className="pt-1 flex flex-col gap-2">
            <div className="flex items-center gap-1.5">
              <input
                type="text"
                value={findQuery}
                onChange={(e) => setFindQuery(e.target.value)}
                placeholder={isFa ? 'عبارت جستجو...' : 'Find text...'}
                className="flex-1 min-w-0 h-8 px-2.5 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)]"
              />
              <input
                type="text"
                value={replaceText}
                onChange={(e) => setReplaceText(e.target.value)}
                placeholder={isFa ? 'جایگزین با...' : 'Replace with...'}
                className="flex-1 min-w-0 h-8 px-2.5 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-subtle)] focus:border-[var(--accent)] focus:outline-none text-xs text-[var(--text-primary)]"
              />
              <button
                type="button"
                onClick={handleReplaceAll}
                disabled={!findQuery}
                className="h-8 px-2.5 rounded-lg text-xs font-semibold bg-[var(--bg-hover)] hover:bg-[var(--accent)] hover:text-white text-[var(--text-primary)] disabled:opacity-40 cursor-pointer transition-[background-color,color] duration-150 shrink-0"
              >
                {isFa ? 'جایگزینی' : 'Replace'}
              </button>
            </div>
          </div>
        )}
      </div>

      {/* Subtle Cache Status Strip */}
      {activeCacheEntry && (
        <div className="shrink-0 px-3 py-2 border-b border-[var(--border-subtle)] bg-[var(--bg-elevated)]/40 flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 min-w-0 text-xs">
            <History className="w-3.5 h-3.5 text-[var(--accent)] shrink-0" />
            <div className="min-w-0">
              <p className="text-[var(--text-secondary)] truncate">
                <span className="text-[var(--text-muted)]">
                  {isFa ? 'کش شده برای: ' : 'Cached for: '}
                </span>
                <span className="font-medium text-[var(--text-primary)]">
                  {activeCacheEntry.fileName}
                </span>
                {activeCacheEntry.checkpoint &&
                  activeCacheEntry.checkpoint.completedChunks > 0 &&
                  activeCacheEntry.checkpoint.completedChunks <
                    activeCacheEntry.checkpoint.totalChunks && (
                    <span className="ms-1.5 text-[var(--warning)] font-medium tabular-nums">
                      (
                      {isFa
                        ? `${activeCacheEntry.checkpoint.completedChunks}/${activeCacheEntry.checkpoint.totalChunks} قطعه`
                        : `${activeCacheEntry.checkpoint.completedChunks}/${activeCacheEntry.checkpoint.totalChunks} chunks`}
                      )
                    </span>
                  )}
              </p>
              {!hasVideo && (
                <p className="text-[var(--text-muted)] truncate">
                  {isFa
                    ? 'برای پخش یا خروجی، همین ویدیو را دوباره انتخاب کنید'
                    : 'Re-select this video to preview or export'}
                </p>
              )}
            </div>
          </div>

          <button
            type="button"
            onClick={onClearCache}
            className="shrink-0 h-7 px-2.5 rounded-md text-xs font-medium text-[var(--text-secondary)] hover:text-[var(--danger)] hover:bg-[var(--danger)]/10 border border-[var(--border-subtle)] cursor-pointer transition-[background-color,color] duration-150"
          >
            {isFa ? 'پاک کردن کش' : 'Clear Cache'}
          </button>
        </div>
      )}

      {/* Scrollable Cues List */}
      <div className="flex-1 overflow-y-auto divide-y divide-[var(--border-subtle)]">
        {cues.length === 0 ? (
          <div className="p-8 text-center space-y-2">
            <p className="text-sm font-medium text-[var(--text-secondary)]">
              {isFa ? 'هنوز زیرنویسی وجود ندارد' : 'No subtitles yet'}
            </p>
            <p className="text-xs text-[var(--text-muted)]">
              {isFa
                ? 'از تب تولید هوشمند استفاده کنید یا دستی خط اضافه کنید.'
                : 'Use AI Generate or add a cue manually.'}
            </p>
          </div>
        ) : (
          cues.map((cue, cueIdx) => {
            const isCueActive = cue.id === activeCueId;
            const selectedWord =
              selected?.cueId === cue.id
                ? cue.words.find((w) => w.id === selected.wordId) ?? null
                : null;
            const selectedWordIdx = selectedWord
              ? cue.words.findIndex((w) => w.id === selectedWord.id)
              : -1;

            return (
              <div
                key={cue.id}
                className={`p-3.5 transition-[background-color,border-color] duration-150 border-s-2 ${
                  isCueActive
                    ? 'border-s-[var(--accent)] bg-[var(--accent-soft)]/50'
                    : 'border-s-transparent hover:bg-[var(--bg-elevated)]/40'
                }`}
              >
                {/* Cue Meta Row */}
                <div className="flex items-center justify-between gap-2 mb-2">
                  <button
                    type="button"
                    onClick={() => onSeekTo(cue.start)}
                    dir="ltr"
                    className="text-xs font-medium tabular-nums text-[var(--text-secondary)] hover:text-[var(--accent)] cursor-pointer transition-[color] duration-150"
                  >
                    {formatShortTime(cue.start)} — {formatShortTime(cue.end)}
                  </button>

                  <div className="flex items-center gap-1">
                    {cueIdx < cues.length - 1 && (
                      <button
                        type="button"
                        onClick={() => handleMergeWithNext(cueIdx)}
                        title={isFa ? 'ادغام با خط بعدی' : 'Merge with next cue'}
                        className="w-7 h-7 rounded-md flex items-center justify-center text-[var(--text-muted)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer transition-[background-color,color] duration-150"
                      >
                        <Merge className="w-3.5 h-3.5" />
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => handleDeleteCue(cue.id)}
                      title={isFa ? 'حذف خط' : 'Delete cue'}
                      className="w-7 h-7 rounded-md flex items-center justify-center text-[var(--text-muted)] hover:text-[var(--danger)] hover:bg-[var(--danger)]/10 cursor-pointer transition-[background-color,color] duration-150"
                    >
                      <Trash2 className="w-3.5 h-3.5" />
                    </button>
                  </div>
                </div>

                {/* Interactive Word Tokens */}
                <div
                  dir={cue.direction || detectTextDirection(cue.words.map((w) => w.word).join(' '))}
                  className="flex flex-wrap gap-1.5"
                >
                  {cue.words.map((word) => {
                    const isWordPlaying =
                      currentTime >= word.start && currentTime <= word.end;
                    const isWordSelected =
                      selected?.cueId === cue.id && selected?.wordId === word.id;
                    const matchesFind =
                      findQuery.length > 0 && word.word.includes(findQuery);

                    return (
                      <button
                        key={word.id}
                        type="button"
                        onClick={() => {
                          setSelected(
                            isWordSelected
                              ? null
                              : { cueId: cue.id, wordId: word.id }
                          );
                          onSeekTo(word.start);
                        }}
                        className={`px-2 py-1 rounded-md text-[13px] font-medium border cursor-pointer transition-[background-color,border-color,color] duration-150 ${
                          isWordSelected
                            ? 'bg-[var(--accent)] text-white border-[var(--accent)]'
                            : isWordPlaying
                              ? 'bg-[var(--accent-soft)] text-[var(--accent)] border-[var(--accent)]/40'
                              : matchesFind
                                ? 'bg-[var(--warning)]/20 text-[var(--text-primary)] border-[var(--warning)]/50'
                                : 'bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border-[var(--border-subtle)]'
                        }`}
                      >
                        {word.word}
                      </button>
                    );
                  })}
                </div>

                {/* Attached Word Inspector */}
                {selectedWord && (
                  <div className="mt-3 pt-3 border-t border-[var(--border-subtle)] space-y-2.5">
                    <div className="flex items-center justify-between gap-2">
                      <span className="text-xs font-semibold text-[var(--text-secondary)]">
                        {isFa ? 'ویرایش کلمه انتخاب‌شده' : 'Edit selected word'}
                      </span>
                      <button
                        type="button"
                        onClick={() => setSelected(null)}
                        aria-label={isFa ? 'بستن' : 'Close'}
                        className="w-6 h-6 rounded-md flex items-center justify-center text-[var(--text-muted)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-elevated)] cursor-pointer"
                      >
                        <X className="w-3.5 h-3.5" />
                      </button>
                    </div>

                    {/* Text Input */}
                    <input
                      type="text"
                      value={selectedWord.word}
                      onChange={(e) =>
                        handleWordUpdate(cue.id, selectedWord.id, {
                          word: e.target.value,
                        })
                      }
                      className="w-full h-9 px-3 rounded-lg bg-[var(--bg-elevated)] border border-[var(--border-strong)] focus:border-[var(--accent)] focus:outline-none text-sm font-medium text-[var(--text-primary)]"
                    />

                    {/* Start / End Timing Steppers */}
                    <div className="grid grid-cols-2 gap-2" dir="ltr">
                      <div className="space-y-1">
                        <label className="block text-xs text-[var(--text-muted)]">
                          {isFa ? 'شروع (ثانیه)' : 'Start (s)'}
                        </label>
                        <div className="flex items-center bg-[var(--bg-elevated)] border border-[var(--border-subtle)] rounded-lg overflow-hidden">
                          <button
                            type="button"
                            onClick={() =>
                              handleWordUpdate(cue.id, selectedWord.id, {
                                start: Math.max(0, selectedWord.start - 0.05),
                              })
                            }
                            aria-label="Decrease start time"
                            className="w-7 h-8 flex items-center justify-center hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] cursor-pointer"
                          >
                            <Minus className="w-3 h-3" />
                          </button>
                          <input
                            type="number"
                            step={0.05}
                            min={0}
                            value={selectedWord.start}
                            onChange={(e) =>
                              handleWordUpdate(cue.id, selectedWord.id, {
                                start: parseFloat(e.target.value) || 0,
                              })
                            }
                            className="w-full min-w-0 h-8 bg-transparent text-center text-xs tabular-nums text-[var(--text-primary)] focus:outline-none"
                          />
                          <button
                            type="button"
                            onClick={() =>
                              handleWordUpdate(cue.id, selectedWord.id, {
                                start: selectedWord.start + 0.05,
                              })
                            }
                            aria-label="Increase start time"
                            className="w-7 h-8 flex items-center justify-center hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] cursor-pointer"
                          >
                            <Plus className="w-3 h-3" />
                          </button>
                        </div>
                      </div>

                      <div className="space-y-1">
                        <label className="block text-xs text-[var(--text-muted)]">
                          {isFa ? 'پایان (ثانیه)' : 'End (s)'}
                        </label>
                        <div className="flex items-center bg-[var(--bg-elevated)] border border-[var(--border-subtle)] rounded-lg overflow-hidden">
                          <button
                            type="button"
                            onClick={() =>
                              handleWordUpdate(cue.id, selectedWord.id, {
                                end: Math.max(
                                  selectedWord.start + 0.05,
                                  selectedWord.end - 0.05
                                ),
                              })
                            }
                            aria-label="Decrease end time"
                            className="w-7 h-8 flex items-center justify-center hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] cursor-pointer"
                          >
                            <Minus className="w-3 h-3" />
                          </button>
                          <input
                            type="number"
                            step={0.05}
                            min={selectedWord.start + 0.05}
                            value={selectedWord.end}
                            onChange={(e) =>
                              handleWordUpdate(cue.id, selectedWord.id, {
                                end: parseFloat(e.target.value) || selectedWord.start + 0.1,
                              })
                            }
                            className="w-full min-w-0 h-8 bg-transparent text-center text-xs tabular-nums text-[var(--text-primary)] focus:outline-none"
                          />
                          <button
                            type="button"
                            onClick={() =>
                              handleWordUpdate(cue.id, selectedWord.id, {
                                end: selectedWord.end + 0.05,
                              })
                            }
                            aria-label="Increase end time"
                            className="w-7 h-8 flex items-center justify-center hover:bg-[var(--bg-hover)] text-[var(--text-secondary)] cursor-pointer"
                          >
                            <Plus className="w-3 h-3" />
                          </button>
                        </div>
                      </div>
                    </div>

                    {/* Word Actions */}
                    <div className="flex items-center justify-between gap-1.5 pt-0.5">
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() =>
                            handleAddWordAfter(cue.id, selectedWord.id)
                          }
                          className="h-7 px-2.5 rounded-md text-xs font-medium bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] flex items-center gap-1 cursor-pointer"
                        >
                          <Plus className="w-3 h-3" />
                          <span>{isFa ? 'کلمه بعد' : 'Add After'}</span>
                        </button>

                        {selectedWordIdx > 0 && (
                          <button
                            type="button"
                            onClick={() =>
                              handleSplitAtWord(cue.id, selectedWord.id)
                            }
                            className="h-7 px-2.5 rounded-md text-xs font-medium bg-[var(--bg-elevated)] hover:bg-[var(--bg-hover)] text-[var(--text-primary)] border border-[var(--border-subtle)] flex items-center gap-1 cursor-pointer"
                          >
                            <Scissors className="w-3 h-3" />
                            <span>{isFa ? 'جدا کردن خط' : 'Split Cue'}</span>
                          </button>
                        )}
                      </div>

                      <button
                        type="button"
                        onClick={() =>
                          handleDeleteWord(cue.id, selectedWord.id)
                        }
                        className="h-7 px-2.5 rounded-md text-xs font-medium text-[var(--danger)] hover:bg-[var(--danger)]/10 flex items-center gap-1 cursor-pointer"
                      >
                        <Trash2 className="w-3 h-3" />
                        <span>{isFa ? 'حذف' : 'Delete'}</span>
                      </button>
                    </div>
                  </div>
                )}
              </div>
            );
          })
        )}
      </div>
    </div>
  );
};

export const SubtitleEditorPanel = memo(SubtitleEditorPanelInner);

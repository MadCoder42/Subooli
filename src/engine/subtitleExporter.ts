import type { SubtitleCue } from '../types/subtitle';

function pad2(value: number): string {
  return String(value).padStart(2, '0');
}

function pad3(value: number): string {
  return String(value).padStart(3, '0');
}

function splitTimestamp(seconds: number): {
  hours: number;
  minutes: number;
  secs: number;
  millis: number;
} {
  const safeSeconds =
    Number.isFinite(seconds) && seconds > 0 ? seconds : 0;
  const totalMs = Math.round(safeSeconds * 1000);
  const millis = totalMs % 1000;
  const totalSeconds = Math.floor(totalMs / 1000);
  const secs = totalSeconds % 60;
  const totalMinutes = Math.floor(totalSeconds / 60);
  const minutes = totalMinutes % 60;
  const hours = Math.floor(totalMinutes / 60);

  return { hours, minutes, secs, millis };
}

export function formatSrtTime(seconds: number): string {
  const { hours, minutes, secs, millis } = splitTimestamp(seconds);
  return `${pad2(hours)}:${pad2(minutes)}:${pad2(secs)},${pad3(millis)}`;
}

export function formatVttTime(seconds: number): string {
  const { hours, minutes, secs, millis } = splitTimestamp(seconds);
  return `${pad2(hours)}:${pad2(minutes)}:${pad2(secs)}.${pad3(millis)}`;
}

function normalizeCuesForExport(
  cues: SubtitleCue[],
): Array<{ start: number; end: number; text: string }> {
  return cues
    .map((cue) => {
      const text = cue.words
        .map((w) => w.word.trim())
        .filter(Boolean)
        .join(' ')
        .trim();
      const start = Math.max(0, cue.start);
      const end = Math.max(start, cue.end);
      return { start, end, text };
    })
    .filter((entry) => entry.text.length > 0)
    .sort((a, b) => a.start - b.start);
}

export function generateSRT(cues: SubtitleCue[]): string {
  const entries = normalizeCuesForExport(cues);
  if (entries.length === 0) {
    return '';
  }

  return (
    entries
      .map(
        (entry, index) =>
          `${index + 1}\n${formatSrtTime(entry.start)} --> ${formatSrtTime(entry.end)}\n${entry.text}`,
      )
      .join('\n\n') + '\n'
  );
}

export function generateVTT(cues: SubtitleCue[]): string {
  const entries = normalizeCuesForExport(cues);
  if (entries.length === 0) {
    return 'WEBVTT\n';
  }

  const body = entries
    .map(
      (entry) =>
        `${formatVttTime(entry.start)} --> ${formatVttTime(entry.end)}\n${entry.text}`,
    )
    .join('\n\n');

  return `WEBVTT\n\n${body}\n`;
}

export function downloadBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = filename;
  anchor.style.display = 'none';
  document.body.appendChild(anchor);
  anchor.click();
  document.body.removeChild(anchor);
  window.setTimeout(() => {
    URL.revokeObjectURL(url);
  }, 1000);
}

export function downloadTextFile(
  content: string,
  filename: string,
  mimeType = 'text/plain;charset=utf-8',
): void {
  const blob = new Blob([content], { type: mimeType });
  downloadBlob(blob, filename);
}

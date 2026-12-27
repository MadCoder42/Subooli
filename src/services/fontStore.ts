import type { BuiltinFont, CustomFontRecord } from '../types/subtitle';

export const BUILTIN_FONTS: BuiltinFont[] = [
  { name: 'Vazirmatn', family: 'Vazirmatn', script: 'both' },
  { name: 'Lalezar', family: 'Lalezar', script: 'fa' },
  { name: 'Rubik', family: 'Rubik', script: 'both' },
  { name: 'Plus Jakarta Sans', family: 'Plus Jakarta Sans', script: 'en' },
  { name: 'Montserrat', family: 'Montserrat', script: 'en' },
  { name: 'Oswald', family: 'Oswald', script: 'en' },
];

const DB_NAME = 'subooli_fonts_db';
const DB_VERSION = 1;
const STORE_NAME = 'fonts';
const ALLOWED_EXTENSIONS = new Set(['ttf', 'otf', 'woff', 'woff2']);

interface StoredFontRecord extends CustomFontRecord {
  data: ArrayBuffer;
}

const loadedFontFaces = new Map<string, FontFace>();

function isIndexedDbSupported(): boolean {
  return typeof indexedDB !== 'undefined';
}

function openFontsDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    if (!isIndexedDbSupported()) {
      reject(new Error('IndexedDB is not available in this environment.'));
      return;
    }

    const request = indexedDB.open(DB_NAME, DB_VERSION);

    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'id' });
      }
    };

    request.onsuccess = () => resolve(request.result);
    request.onerror = () =>
      reject(request.error || new Error('Failed to open custom fonts database.'));
  });
}

function toPublicRecord(rec: StoredFontRecord): CustomFontRecord {
  return {
    id: rec.id,
    name: rec.name,
    family: rec.family,
    fileName: rec.fileName,
    sizeBytes: rec.sizeBytes,
    format: rec.format,
    addedAt: rec.addedAt,
  };
}

async function getAllStoredRecords(): Promise<StoredFontRecord[]> {
  if (!isIndexedDbSupported()) return [];
  const db = await openFontsDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readonly');
    const store = tx.objectStore(STORE_NAME);
    const req = store.getAll();
    req.onsuccess = () => {
      const records = (req.result as StoredFontRecord[]) || [];
      records.sort((a, b) => b.addedAt - a.addedAt);
      resolve(records);
    };
    req.onerror = () => reject(req.error || new Error('Failed to read custom fonts.'));
    tx.oncomplete = () => db.close();
  });
}

async function registerFontFace(rec: StoredFontRecord): Promise<void> {
  if (typeof FontFace === 'undefined' || typeof document === 'undefined') return;
  if (loadedFontFaces.has(rec.id)) return;

  const face = new FontFace(rec.family, rec.data.slice(0));
  const loaded = await face.load();
  document.fonts.add(loaded);
  loadedFontFaces.set(rec.id, loaded);
}

function slugifyFontName(name: string): string {
  const ascii = name
    .normalize('NFKD')
    .replace(/[^a-zA-Z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, 28);
  return ascii || 'Font';
}

export async function listCustomFonts(): Promise<CustomFontRecord[]> {
  const records = await getAllStoredRecords();
  return records.map(toPublicRecord);
}

export async function loadAllCustomFonts(): Promise<CustomFontRecord[]> {
  const records = await getAllStoredRecords();
  const loaded: CustomFontRecord[] = [];

  for (const rec of records) {
    try {
      await registerFontFace(rec);
    } catch {
      // Keep record listed even if one font fails to register
    }
    loaded.push(toPublicRecord(rec));
  }

  return loaded;
}

export async function uploadCustomFont(file: File): Promise<CustomFontRecord> {
  const fileName = file.name.trim();
  const dotIdx = fileName.lastIndexOf('.');
  const ext = dotIdx >= 0 ? fileName.slice(dotIdx + 1).toLowerCase() : '';

  if (!ALLOWED_EXTENSIONS.has(ext)) {
    throw new Error('Unsupported font format. Please upload .ttf, .otf, .woff, or .woff2.');
  }

  const baseName = dotIdx >= 0 ? fileName.slice(0, dotIdx).trim() : fileName;
  const displayName = baseName || 'Custom Font';
  const shortUid = Math.random().toString(36).slice(2, 7);
  const id = `font_${Date.now().toString(36)}_${shortUid}`;
  const family = `SubooliCustom_${slugifyFontName(displayName)}_${shortUid}`;

  const data = await file.arrayBuffer();
  if (data.byteLength === 0) {
    throw new Error('Font file is empty.');
  }

  // Register and verify font loads cleanly before persisting
  const record: StoredFontRecord = {
    id,
    name: displayName,
    family,
    fileName,
    sizeBytes: data.byteLength,
    format: ext,
    addedAt: Date.now(),
    data,
  };

  try {
    await registerFontFace(record);
  } catch {
    throw new Error('Could not load this font file. The file may be corrupted or unsupported.');
  }

  if (isIndexedDbSupported()) {
    const db = await openFontsDb();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      const store = tx.objectStore(STORE_NAME);
      const req = store.put(record);
      req.onsuccess = () => resolve();
      req.onerror = () => reject(req.error || new Error('Failed to cache font in browser.'));
      tx.oncomplete = () => db.close();
    });
  }

  return toPublicRecord(record);
}

export async function deleteCustomFont(id: string): Promise<void> {
  const existingFace = loadedFontFaces.get(id);
  if (existingFace && typeof document !== 'undefined') {
    try {
      document.fonts.delete(existingFace);
    } catch {
      // ignore if already removed
    }
    loadedFontFaces.delete(id);
  }

  if (!isIndexedDbSupported()) return;

  const db = await openFontsDb();
  await new Promise<void>((resolve, reject) => {
    const tx = db.transaction(STORE_NAME, 'readwrite');
    const store = tx.objectStore(STORE_NAME);
    const req = store.delete(id);
    req.onsuccess = () => resolve();
    req.onerror = () => reject(req.error || new Error('Failed to delete font.'));
    tx.oncomplete = () => db.close();
  });
}

export async function getFontsStorageUsage(): Promise<number> {
  const records = await getAllStoredRecords();
  return records.reduce((sum, rec) => sum + (rec.sizeBytes || 0), 0);
}

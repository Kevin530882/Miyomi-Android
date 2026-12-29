// Deploy as a web app: Execute as me; access Anyone. Authorize Drive access once.
// Set WRITE_KEY in Project Settings > Script properties before deploying.
const FOLDER_ID = '1Xg5qxdQY5geaeTL7FJdGgTg7CSZdCLR6';
const FILE_NAME = 'miyomi-sync-v1.json';
const MAX_BYTES = 10 * 1024 * 1024;
const FIELDS = ['metadata', 'inLibrary', 'watched', 'read', 'position', 'duration', 'bookmark', 'page'];

function response(body) {
  return ContentService.createTextOutput(JSON.stringify(body)).setMimeType(ContentService.MimeType.JSON);
}

function doGet() {
  return response({ ok: true, service: 'miyomi-sync', version: 1 });
}

function validateDocument(document) {
  if (!document || document.version !== 1 || !Array.isArray(document.records) || document.records.length > 100000) {
    throw new Error('Invalid sync document');
  }
  document.records.forEach(record => {
    const key = record.key;
    if (!key || !['video', 'comic'].includes(key.kind) || typeof key.sourceId !== 'string' || !/^-?\d+$/.test(key.sourceId) ||
        typeof key.url !== 'string' || !key.url || typeof key.unitUrl !== 'string' || !FIELDS.includes(key.field) ||
        !Number.isSafeInteger(record.revision) || record.revision < 0 || record.revision > 9007199254740000 ||
        typeof record.device !== 'string' || !record.device || record.device.length > 128 || !('value' in record)) {
      throw new Error('Invalid sync record');
    }
    if (['inLibrary', 'watched', 'read', 'bookmark'].includes(key.field) && typeof record.value !== 'boolean') {
      throw new Error('Expected boolean sync value');
    }
    if (['position', 'duration', 'page'].includes(key.field) && (!Number.isSafeInteger(record.value) || record.value < 0)) {
      throw new Error('Expected nonnegative integer progress');
    }
    if (key.field === 'metadata' && (!record.value || typeof record.value !== 'object' || Array.isArray(record.value))) {
      throw new Error('Expected metadata object');
    }
  });
}

function mergeDocuments(existing, incoming) {
  validateDocument(existing);
  validateDocument(incoming);
  const merged = new Map();
  existing.records.concat(incoming.records).forEach(record => {
    const k = record.key;
    const id = JSON.stringify([k.kind, k.sourceId, k.url, k.unitUrl, k.field]);
    const old = merged.get(id);
    if (!old || record.revision > old.revision || record.revision === old.revision && record.device > old.device) {
      merged.set(id, record);
    }
  });
  const result = { version: 1, records: Array.from(merged.values()) };
  validateDocument(result);
  if (JSON.stringify(result).length > MAX_BYTES) throw new Error('Sync document too large');
  return result;
}

function doPost(event) {
  const lock = LockService.getScriptLock();
  let locked = false;
  try {
    if (!event || !event.postData || event.postData.contents.length > MAX_BYTES) throw new Error('Invalid request size');
    const request = JSON.parse(event.postData.contents);
    const key = PropertiesService.getScriptProperties().getProperty('WRITE_KEY');
    if (!key || request.key !== key || request.folderId !== FOLDER_ID) throw new Error('Invalid sync credentials');
    validateDocument(request.document);
    locked = lock.tryLock(20000);
    if (!locked) throw new Error('Sync busy; retry later');
    const folder = DriveApp.getFolderById(FOLDER_ID);
    const files = folder.getFilesByName(FILE_NAME);
    const file = files.hasNext() ? files.next() : null;
    if (files.hasNext()) throw new Error('Multiple sync state files exist; keep one authoritative state file');
    const existing = file ? JSON.parse(file.getBlob().getDataAsString('UTF-8')) : { version: 1, records: [] };
    const document = mergeDocuments(existing, request.document);
    const content = JSON.stringify(document);
    if (file) file.setContent(content);
    else folder.createFile(FILE_NAME, content, MimeType.PLAIN_TEXT);
    return response({ ok: true, document: document });
  } catch (error) {
    return response({ ok: false, error: String(error.message || error) });
  } finally {
    if (locked) lock.releaseLock();
  }
}

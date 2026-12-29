const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
let content = null;
let writes = 0;
let unlocked = 0;
const file = {
  getBlob: () => ({getDataAsString: () => content}),
  setContent: value => { content = value; writes++; }
};
const context = {
  ContentService: {MimeType: {JSON: 'json'}, createTextOutput: text => ({setMimeType: () => JSON.parse(text)})},
  PropertiesService: {getScriptProperties: () => ({getProperty: () => 'test-key'})},
  LockService: {getScriptLock: () => ({tryLock: () => true, releaseLock: () => { unlocked++; }})},
  MimeType: {PLAIN_TEXT: 'text/plain'},
  DriveApp: {getFolderById: id => {
    assert.equal(id, '1Xg5qxdQY5geaeTL7FJdGgTg7CSZdCLR6');
    return {
      getFilesByName: () => { let consumed = false; return {hasNext: () => content !== null && !consumed, next: () => {consumed = true; return file;}}; },
      createFile: (_name, value) => {content = value; writes++;}
    };
  }}
};
vm.createContext(context);
vm.runInContext(fs.readFileSync(__dirname + '/Code.gs', 'utf8'), context);
const key = {kind: 'comic', sourceId: '9223372036854775806', url: '/title', unitUrl: '/chapter', field: 'read'};
const record = (value, revision, device = 'A') => ({key, value, revision, device});
const send = (records, credential = 'test-key') => context.doPost({postData: {contents: JSON.stringify({key: credential,
  folderId: '1Xg5qxdQY5geaeTL7FJdGgTg7CSZdCLR6', document: {version: 1, records}})}});
assert.equal(send([record(true, 1)]).ok, true);
assert.equal(send([record(false, 2)]).document.records[0].value, false);
assert.equal(send([record(true, 1)]).document.records[0].value, false, 'stale state must not undo unread');
const before = writes;
assert.equal(send([record(true, 3)], 'wrong-key').ok, false);
assert.equal(writes, before, 'invalid credentials must not write');
assert.equal(send([record('invalid', 3)]).ok, false);
assert.equal(writes, before, 'invalid schema must not write');
assert.equal(send([record(true, 2, 'Z')]).document.records[0].value, true, 'stable device tie break');
assert.equal(send([]).document.records[0].key.sourceId, key.sourceId, '64-bit IDs remain exact strings');
assert.ok(unlocked >= 4, 'locks released after requests');
const independent = {...record(10, 3), key: {...key, field: 'page'}};
assert.equal(send([independent]).document.records.length, 2);
const metadata = {...record({name: 'Chapter 1', number: '1.0'}, 4), key: {...key, field: 'metadata'}};
const roundTrip = send([metadata]).document.records.find(item => item.key.field === 'metadata');
assert.equal(roundTrip.value.number, '1.0', 'metadata decimals preserve their canonical string representation');
console.log('Bridge checks passed: merge, resets, stale writes, credentials, schema, IDs, independent fields, locks.');

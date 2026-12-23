import test from 'node:test';
import assert from 'node:assert/strict';
import {createDeviceKey,readCredential,readCandidate,saveCredential,saveCandidate,saveRegistration,readRegistration,clearRegistration} from '../src/pages/my-attendance/credential.ts';
const values=new Map();
globalThis.localStorage={getItem:key=>values.get(key)??null,setItem:(key,value)=>values.set(key,value),removeItem:key=>values.delete(key)};
test('device proof is 32 random bytes encoded as canonical Base64URL',()=>{
  const a=createDeviceKey(),b=createDeviceKey();
  assert.match(a,/^[A-Za-z0-9_-]{43}$/);assert.notEqual(a,b);
  assert.equal(Buffer.from(a,'base64url').length,32);
  assert.equal(Buffer.from(a,'base64url').toString('base64url'),a);
});
test('pending replacement preserves old proof and uses candidate only when server reports it active',()=>{
  values.clear();
  const old={deviceId:1,key:createDeviceKey()},candidate={deviceId:2,key:createDeviceKey(),label:'Synthetic'};
  saveCredential(10,20,old);saveCandidate(10,20,candidate);
  assert.equal(readCredential(10,20,1).deviceId,1);
  assert.equal(readCredential(10,20,2).deviceId,2);
  assert.equal(readCredential(10,20,3),null);
  assert.equal(readCredential(10,20,null),null);
  assert.equal(readCredential(11,20,2),null);assert.equal(readCandidate(10,21),null);
  assert.deepEqual(readCredential(10,20),old);
});
test('a damaged replacement never substitutes the old device for the active one', () => {
  values.clear();
  const old = { deviceId: 1, key: createDeviceKey() };
  saveCredential(10, 20, old);
  saveCandidate(10, 20, { deviceId: 2, label: 'Replacement', key: 'incomplete' });
  assert.equal(readCredential(10, 20, 2), null);
  assert.deepEqual(readCredential(10, 20, 1), old);
});

test('registration retry retains request and proof until response is persisted',()=>{
  const attempt={requestKey:crypto.randomUUID(),label:'Synthetic',deviceKey:createDeviceKey()};
  saveRegistration(10,20,attempt);assert.deepEqual(readRegistration(10,20),attempt);
  clearRegistration(10,20);assert.equal(readRegistration(10,20),null);
});

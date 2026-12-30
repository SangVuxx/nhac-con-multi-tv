import {readFileSync} from 'node:fs';
import {after, before, beforeEach, test} from 'node:test';
import assert from 'node:assert/strict';
import {
  initializeTestEnvironment, assertSucceeds, assertFails
} from '@firebase/rules-unit-testing';
import {
  doc, collection, getDoc, getDocs, setDoc, updateDoc, deleteDoc,
  writeBatch, query, limit, where, serverTimestamp, Timestamp, setLogLevel
} from 'firebase/firestore';

setLogLevel('silent'); // expected permission-denied assertions should not swamp the report
const projectId = 'demo-nhac-con-multi-tv';
if (!process.env.FIRESTORE_EMULATOR_HOST) {
  throw new Error('Run via the isolated Firestore emulator; never test a real project.');
}
const rules = readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8');
const family = 'owner-one', family2 = 'owner-two', otherAdmin = 'parent-two';
const tvId = 'tv-one', tv2Id = 'tv-two', otherTv = 'tv-three';
const deviceId = '10000000-0000-4000-8000-000000000001';
const device2Id = '10000000-0000-4000-8000-000000000002';
const otherDeviceId = '10000000-0000-4000-8000-000000000003';
const commandId = '20000000-0000-4000-8000-000000000001';
const commandId2 = '20000000-0000-4000-8000-000000000002';
let env, owner, owner2, admin, tv, tv2, tv3, stranger, unsigned, unverified;
const now = () => Math.floor(Date.now() / 1000);
const familyDoc = uid => 'families/' + uid;
const memberDoc = (f, a) => familyDoc(f) + '/members/' + a;
const inviteDoc = (f, t) => familyDoc(f) + '/enrollments/' + t;
const deviceDoc = (f, t) => familyDoc(f) + '/devices/' + t;
const commandDoc = (f, t, id) => deviceDoc(f,t) + '/commands/' + id;
const receiptDoc = (f, t, id) => deviceDoc(f,t) + '/receipts/' + id;
const snapshotDoc = (f,t) => deviceDoc(f,t) + '/state/current';
const parent = (uid, verified = true) => env.authenticatedContext(uid, {
  email: uid + '@example.test', email_verified: verified,
  firebase: {sign_in_provider: 'password', identities: {}}
}).firestore();
const television = uid => env.authenticatedContext(uid, {
  firebase: {sign_in_provider: 'anonymous', identities: {}}
}).firestore();

function familyData() {
  return {schema_version: 1, name: 'Nhà mình', created_at: serverTimestamp()};
}
function invitation(id, expiry = Date.now() + 90000) {
  return {device_id: id, created_at: serverTimestamp(), expires_at: Timestamp.fromMillis(expiry)};
}
function deviceData(id) {
  return {device_id: id, name: 'TV phòng khách', active: true, created_at: serverTimestamp()};
}
function enrollment(db, f, t, id) {
  const batch = writeBatch(db);
  batch.set(doc(db, 'tvBindings/' + t), {family_uid:f, device_id:id});
  batch.set(doc(db, deviceDoc(f,t)), deviceData(id));
  return batch.commit();
}
async function pair(p,tvDb,f,t,id) {
  await assertSucceeds(setDoc(doc(p,inviteDoc(f,t)),invitation(id)));
  await assertSucceeds(enrollment(tvDb,f,t,id));
}
function command(actor = family, patch = {}) {
  const time = now();
  return {actor_uid: actor, created_at: serverTimestamp(), command: {
    schema_version:1, command_id:commandId, device_id:deviceId, issued_at:time,
    expires_at:time+100, type:'GRANT_MINUTES', target_local_date:'2026-12-30', payload:{minutes:15}, ...patch
  }};
}
function receipt(patch={}) {
  return {received_at: serverTimestamp(), receipt:{
    schema_version:1, command_id:commandId, device_id:deviceId, policy_revision:0,
    status:'applied', reason:'ok', finished_at:now(), ...patch
  }};
}
function snapshot(patch={}) {
  return {updated_at:serverTimestamp(), local_date:'2026-12-30', used_seconds:120,
    remaining_seconds:5280, policy_revision:1, manual_lock:false, ...patch};
}
async function setupDevices() {
  await pair(owner,tv,family,tvId,deviceId);
  await pair(owner,tv2,family,tv2Id,device2Id);
  await pair(owner2,tv3,family2,otherTv,otherDeviceId);
}
async function send(db=owner, actor=family, patch={}, t=tvId, id=commandId) {
  return setDoc(doc(db, commandDoc(family,t,id)), command(actor,{command_id:id,...patch}));
}

before(async () => {
  env = await initializeTestEnvironment({projectId, firestore:{rules}});
});
after(async () => { if (env) await env.cleanup(); });
beforeEach(async () => {
  await env.clearFirestore();
  owner=parent(family); owner2=parent(family2); admin=parent(otherAdmin);
  stranger=parent('stranger'); unverified=parent('unverified', false);
  tv=television(tvId); tv2=television(tv2Id); tv3=television(otherTv);
  unsigned=env.unauthenticatedContext().firestore();
  await assertSucceeds(setDoc(doc(owner,familyDoc(family)),familyData()));
  await assertSucceeds(setDoc(doc(owner2,familyDoc(family2)),familyData()));
  await assertSucceeds(setDoc(doc(owner,memberDoc(family,otherAdmin)),{role:'admin',active:true}));
});

test('verified family owner and admin can read; unauthenticated, unverified, anonymous and other families cannot', async () => {
  for (const db of [owner,admin]) await assertSucceeds(getDoc(doc(db,familyDoc(family))));
  for (const db of [unsigned,unverified,tv,stranger,owner2])
    await assertFails(getDoc(doc(db,familyDoc(family))));
  await assertFails(setDoc(doc(unverified,familyDoc('unverified')),familyData()));
  await assertFails(setDoc(doc(tv,familyDoc(tvId)),familyData()));
  await assertFails(getDocs(query(collection(owner,'families'),limit(10))));
  await assertFails(setDoc(doc(owner,'unknown/x'),{}));
});
test('only owner assigns admin; no self promotion, other role, or admin escalation', async () => {
  await assertFails(setDoc(doc(stranger,memberDoc(family,'stranger')),{role:'admin',active:true}));
  await assertFails(setDoc(doc(admin,memberDoc(family,'stranger')),{role:'admin',active:true}));
  await assertFails(setDoc(doc(owner,memberDoc(family,'stranger')),{role:'owner',active:true}));
  await assertFails(setDoc(doc(owner,memberDoc(family,family)),{role:'admin',active:true}));
  await assertSucceeds(setDoc(doc(owner,memberDoc(family,'stranger')),{role:'admin',active:true}));
  await assertSucceeds(getDoc(doc(stranger,familyDoc(family))));
});
test('owner invitation then atomic anonymous TV enrollment, two independent devices', async () => {
  await setupDevices();
  const devices = await assertSucceeds(getDocs(query(collection(admin,familyDoc(family)+'/devices'),limit(50))));
  assert.deepEqual(devices.docs.map(d=>d.data().device_id).sort(),[deviceId,device2Id]);
  await assertSucceeds(getDoc(doc(tv,deviceDoc(family,tvId))));
  await assertFails(getDoc(doc(tv,deviceDoc(family,tv2Id))));
  await assertFails(getDoc(doc(owner2,deviceDoc(family,tvId))));
  await assertFails(getDocs(collection(owner,familyDoc(family)+'/devices')));
  await assertFails(getDocs(query(collection(tv,familyDoc(family)+'/devices'),limit(20))));
});
test('enrollment requires owner invitation, exact TV UID, live TTL, matching UUID and atomic binding', async () => {
  await assertFails(enrollment(tv,family,tvId,deviceId));
  await assertFails(setDoc(doc(admin,inviteDoc(family,tvId)),invitation(deviceId)));
  await assertFails(setDoc(doc(owner,inviteDoc(family,tvId)),invitation(deviceId,Date.now()+240000)));
  await assertFails(setDoc(doc(owner,inviteDoc(family,tvId)),invitation(deviceId,Date.now()-5000)));
  await assertSucceeds(setDoc(doc(owner,inviteDoc(family,tvId)),invitation(deviceId)));
  await assertFails(getDoc(doc(tv2,inviteDoc(family,tvId))));
  await assertSucceeds(getDoc(doc(tv,inviteDoc(family,tvId))));
  await assertFails(enrollment(tv2,family,tvId,deviceId));
  await assertFails(enrollment(owner,family,tvId,deviceId));
  await assertFails(enrollment(tv,family,tvId,otherDeviceId));
  await assertFails(setDoc(doc(tv,'tvBindings/'+tvId),{family_uid:family,device_id:deviceId}));
  await assertFails(setDoc(doc(tv,deviceDoc(family,tvId)),deviceData(deviceId)));
  await assertSucceeds(enrollment(tv,family,tvId,deviceId));
  await assertFails(setDoc(doc(owner2,inviteDoc(family2,tvId)),invitation(deviceId)));
  await assertFails(enrollment(tv,family2,tvId,deviceId));
});
test('expired offer cannot enroll even if old record exists', async () => {
  await env.withSecurityRulesDisabled(async ctx => {
    await setDoc(doc(ctx.firestore(),inviteDoc(family,tvId)),invitation(deviceId, Date.now()-1000));
  });
  await assertFails(enrollment(tv,family,tvId,deviceId));
});
test('all five supported daily commands are creatable only for bound target, each TV separate', async () => {
  await setupDevices();
  await assertSucceeds(send());
  await assertSucceeds(send(admin,otherAdmin,{type:'SET_MANUAL_LOCK',payload:{enabled:true}},tvId,commandId2));
  for (const [index,type] of ['FREE_TODAY','RESET_TODAY','END_BREAK'].entries()) {
    const id='30000000-0000-4000-8000-00000000000'+index;
    await assertSucceeds(send(owner,family,{type,payload:{}},tvId,id));
  }
  await assertFails(send(owner,family,{},tv2Id));
  await assertSucceeds(send(owner,family,{device_id:device2Id},tv2Id));
  const fetched=await assertSucceeds(getDocs(query(collection(tv,deviceDoc(family,tvId)+'/commands'),
    where('command.expires_at','>', now()-1),limit(50))));
  assert.equal(fetched.size,5);
  await assertFails(getDocs(query(collection(tv2,deviceDoc(family,tvId)+'/commands'),limit(50))));
});
test('no actor spoofing, anonymous or other-family commands, unknown device or injected fields', async () => {
  await setupDevices();
  for (const db of [tv,tv2,owner2,stranger,unsigned,unverified]) await assertFails(send(db));
  await assertFails(send(admin,family));
  await assertFails(send(owner,otherAdmin));
  await assertFails(send(owner,family,{},'unknown-tv'));
  await assertFails(send(owner,family,{actor_uid:family}));
  await assertFails(send(owner,family,{type:'SHELL',payload:{}}));
  await assertFails(send(owner,family,{type:'UPDATE_POLICY',payload:{}})); // not activated yet
  await assertFails(setDoc(doc(owner,commandDoc(family,tvId,commandId)),{...command(),extra:'secret'}));
});
test('strict command payload, target, version, UUID and expiry checks', async () => {
  await setupDevices();
  for (const patch of [
    {payload:{minutes:120}}, {payload:{minutes:15,extra:true}},
    {type:'FREE_TODAY',payload:{minutes:15}}, {type:'SET_MANUAL_LOCK',payload:{enabled:'true'}},
    {schema_version:2}, {device_id:device2Id}, {command_id:commandId2}, {target_local_date:'today'},
    {issued_at:now()-200,expires_at:now()-100},
    {issued_at:now()+90,expires_at:now()+120}, {issued_at:now(),expires_at:now()+240},
  ]) {
    await assertFails(setDoc(doc(owner,commandDoc(family,tvId,commandId)),command(family,patch)));
  }
  await assertSucceeds(send());
});
test('immutable commands, no client deletion or mutation', async () => {
  await setupDevices(); await assertSucceeds(send());
  for (const db of [owner,admin,tv]) {
    await assertFails(updateDoc(doc(db,commandDoc(family,tvId,commandId)),{'command.payload.minutes':60}));
    await assertFails(deleteDoc(doc(db,commandDoc(family,tvId,commandId))));
  }
});
test('only the target TV can submit a strict terminal receipt for an existing command', async () => {
  await setupDevices(); await assertSucceeds(send());
  for (const db of [owner,admin,tv2,tv3,stranger,unsigned])
    await assertFails(setDoc(doc(db,receiptDoc(family,tvId,commandId)),receipt()));
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId2)),receipt({command_id:commandId2})));
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt({status:'pending'})));
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt({status:'applied',reason:'wrong_day'})));
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt({device_id:device2Id})));
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt({data:{pin:'1234'}})));
  await assertSucceeds(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt()));
  assert.equal((await getDoc(doc(owner,receiptDoc(family,tvId,commandId)))).data().receipt.status,'applied');
  await assertFails(updateDoc(doc(tv,receiptDoc(family,tvId,commandId)),{'receipt.status':'rejected'}));
  await assertFails(getDoc(doc(owner2,receiptDoc(family,tvId,commandId))));
});
test('expired receipt allowed only when expiry elapsed; late applied receipt denied', async () => {
  await setupDevices();
  const expired = now()-10;
  // Historical command is only fixture data; normal writes reject expired commands.
  await env.withSecurityRulesDisabled(async ctx=>{
    await setDoc(doc(ctx.firestore(),commandDoc(family,tvId,commandId)),
      command(family,{issued_at:expired-100,expires_at:expired}));
  });
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt()));
  await assertSucceeds(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt({status:'expired',reason:'expired'})));
});
test('snapshot owner read-only, TV writes only own bounded aggregate fields, no raw history', async () => {
  await setupDevices();
  for (const db of [owner,admin,tv2,tv3,stranger,unsigned])
    await assertFails(setDoc(doc(db,snapshotDoc(family,tvId)),snapshot()));
  await assertFails(setDoc(doc(tv,snapshotDoc(family,tvId)),snapshot({used_seconds:-1})));
  await assertFails(setDoc(doc(tv,snapshotDoc(family,tvId)),snapshot({video_title:'private'})));
  await assertFails(setDoc(doc(tv,snapshotDoc(family,tvId)),snapshot({updated_at:Timestamp.fromMillis(0)})));
  await assertSucceeds(setDoc(doc(tv,snapshotDoc(family,tvId)),snapshot()));
  await assertSucceeds(setDoc(doc(tv,snapshotDoc(family,tvId)),snapshot({remaining_seconds:null})));
  await assertSucceeds(getDoc(doc(admin,snapshotDoc(family,tvId))));
  await assertFails(getDoc(doc(owner2,snapshotDoc(family,tvId))));
});
test('owner revokes a member and TV sees current member status, cannot enumerate members', async () => {
  await setupDevices();
  await assertSucceeds(getDoc(doc(tv,memberDoc(family,otherAdmin))));
  await assertFails(getDocs(query(collection(tv,familyDoc(family)+'/members'),limit(50))));
  await assertSucceeds(send(admin, otherAdmin));
  await assertSucceeds(updateDoc(doc(owner,memberDoc(family,otherAdmin)),{active:false}));
  assert.equal((await getDoc(doc(tv,memberDoc(family,otherAdmin)))).data().active,false);
  await assertFails(send(admin,otherAdmin,{},tvId,commandId2));
  await assertFails(getDoc(doc(admin,deviceDoc(family,tvId))));
});
test('device revocation stops commands, snapshot and receipts and cannot be reenabled', async () => {
  await setupDevices(); await assertSucceeds(send());
  await assertFails(updateDoc(doc(admin,deviceDoc(family,tvId)),{active:false}));
  await assertSucceeds(updateDoc(doc(owner,deviceDoc(family,tvId)),{active:false}));
  await assertFails(send(owner,family,{},tvId,commandId2));
  await assertFails(getDoc(doc(tv,commandDoc(family,tvId,commandId))));
  await assertFails(setDoc(doc(tv,snapshotDoc(family,tvId)),snapshot()));
  await assertFails(setDoc(doc(tv,receiptDoc(family,tvId,commandId)),receipt()));
  await assertFails(updateDoc(doc(owner,deviceDoc(family,tvId)),{active:true}));
  await assertFails(updateDoc(doc(tv,deviceDoc(family,tvId)),{active:true}));
  await assertSucceeds(send(owner,family,{device_id:device2Id},tv2Id));
});
test('TV can revoke itself without deleting or affecting another TV', async () => {
  await setupDevices();
  await assertFails(updateDoc(doc(tv,deviceDoc(family,tv2Id)),{active:false}));
  await assertFails(updateDoc(doc(tv,deviceDoc(family,tvId)),{name:'changed'}));
  await assertSucceeds(updateDoc(doc(tv,deviceDoc(family,tvId)),{active:false}));
  await assertFails(getDoc(doc(tv,deviceDoc(family,tvId))));
  await assertSucceeds(setDoc(doc(tv2,snapshotDoc(family,tv2Id)),snapshot()));
  await assertFails(deleteDoc(doc(owner,deviceDoc(family,tvId))));
});

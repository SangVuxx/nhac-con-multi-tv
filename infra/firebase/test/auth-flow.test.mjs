import {after, test} from 'node:test';
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {initializeApp, deleteApp} from 'firebase/app';
import {
  getAuth, connectAuthEmulator, createUserWithEmailAndPassword, signInAnonymously,
  sendEmailVerification, applyActionCode, reload, getIdToken, signOut
} from 'firebase/auth';
import {
  getFirestore, connectFirestoreEmulator, doc, setDoc, getDocFromServer,
  writeBatch, serverTimestamp, Timestamp, updateDoc, terminate, setLogLevel
} from 'firebase/firestore';

const projectId = 'demo-nhac-con-multi-tv';
const firestoreHost = '127.0.0.1:8080';
const authHost = '127.0.0.1:9099';
if (process.env.FIRESTORE_EMULATOR_HOST !== firestoreHost
    || process.env.FIREBASE_AUTH_EMULATOR_HOST !== authHost) {
  throw new Error('Integration tests require both loopback emulators; no production fallback.');
}
setLogLevel('silent');
const apps = [];
function client(label) {
  const app = initializeApp({projectId, apiKey:'demo-test-only', authDomain:'localhost'}, label+'-'+randomUUID());
  const auth=getAuth(app);
  connectAuthEmulator(auth, 'http://'+authHost, {disableWarnings:true});
  const db=getFirestore(app);
  connectFirestoreEmulator(db, '127.0.0.1',8080);
  apps.push({app,auth,db});
  return {auth,db};
}
async function parent(c) {
  const email=randomUUID()+'@example.test';
  const {user}=await createUserWithEmailAndPassword(c.auth,email,'Fixture-'+randomUUID());
  return user;
}
async function verify(c,user) {
  await sendEmailVerification(user);
  const response=await fetch('http://'+authHost+'/emulator/v1/projects/'+projectId+'/oobCodes');
  assert.equal(response.status,200);
  const data=await response.json();
  const code=data.oobCodes.find(x=>x.email===user.email && x.requestType==='VERIFY_EMAIL');
  assert.ok(code, 'Auth emulator generated verification code');
  await applyActionCode(c.auth,code.oobCode);
  await reload(user);
  assert.equal(user.emailVerified,true);
  await getIdToken(user,true);
}
const currentSecond=()=>Math.floor(Date.now()/1000);
function isDenied(error) {return error?.code==='permission-denied';}
async function deny(work) {await assert.rejects(work,isDenied);}
function family(c,ownerUid) {return doc(c.db,'families',ownerUid);}
function member(c,ownerUid,adminUid) {return doc(c.db,'families',ownerUid,'members',adminUid);}
function device(c,ownerUid,tvUid) {return doc(c.db,'families',ownerUid,'devices',tvUid);}
function command(c,ownerUid,tvUid,cmdId) {return doc(c.db,'families',ownerUid,'devices',tvUid,'commands',cmdId);}
function receipt(c,ownerUid,tvUid,cmdId) {return doc(c.db,'families',ownerUid,'devices',tvUid,'receipts',cmdId);}
function snapshot(c,ownerUid,tvUid) {return doc(c.db,'families',ownerUid,'devices',tvUid,'state','current');}
async function enroll(p,t,ownerUid,tvUid,deviceId) {
  await setDoc(doc(p.db,'families',ownerUid,'enrollments',tvUid),{
    device_id:deviceId, created_at:serverTimestamp(), expires_at:Timestamp.fromMillis(Date.now()+90000)
  });
  // Wire-level integration only: QR/physical TV approval is a runtime gate.
  const batch=writeBatch(t.db);
  batch.set(doc(t.db,'tvBindings',tvUid), {family_uid:ownerUid,device_id:deviceId});
  batch.set(device(t,ownerUid,tvUid),{device_id:deviceId,name:'Demo TV',active:true,created_at:serverTimestamp()});
  await batch.commit();
}
function daily(actor,dev,id) {
  const issued=currentSecond();
  return {actor_uid:actor,created_at:serverTimestamp(),command:{
    schema_version:1,command_id:id,device_id:dev,issued_at:issued,expires_at:issued+100,
    type:'GRANT_MINUTES',payload:{minutes:30},target_local_date:'2026-12-30'
  }};
}
after(async () => {
  await Promise.allSettled(apps.map(async ({app,auth,db})=>{
    await signOut(auth);
    await terminate(db);
    await deleteApp(app);
  }));
});

test('real Auth + Firestore SDK emulator: verified owner/admin, anonymous TV, enrollment, command, receipt, isolation, revoke', {timeout:60000}, async () => {
  const p=client('owner'),a=client('admin'),o=client('outsider'),t=client('tv'),t2=client('tv2');
  const user=await parent(p), adminUser=await parent(a), outsider=await parent(o);
  const ownerUid=user.uid, adminUid=adminUser.uid;
  const f=family(p,ownerUid);
  const familyData=()=>({schema_version:1,name:'Demo family',created_at:serverTimestamp()});
  await deny(setDoc(f,familyData())); // Actual unverified Firebase Auth token denied.
  await verify(p,user);
  await verify(a,adminUser);
  await verify(o,outsider);
  await setDoc(f,familyData());
  await deny(getDocFromServer(family(o,ownerUid)));
  await setDoc(member(p,ownerUid,adminUid),{role:'admin',active:true});
  assert.equal((await getDocFromServer(family(a,ownerUid))).data().name,'Demo family');

  const {user:tvUser}=await signInAnonymously(t.auth);
  const {user:tv2User}=await signInAnonymously(t2.auth);
  const tUid=tvUser.uid, t2Uid=tv2User.uid, dId=randomUUID(), d2Id=randomUUID(), cmdId=randomUUID();
  assert.notEqual(tUid,t2Uid);
  await enroll(p,t,ownerUid,tUid,dId);
  await enroll(p,t2,ownerUid,t2Uid,d2Id);
  await deny(getDocFromServer(device(t,ownerUid,t2Uid)));
  await deny(getDocFromServer(device(o,ownerUid,tUid)));
  await deny(setDoc(command(a,ownerUid,tUid,cmdId),daily(ownerUid,dId,cmdId)));
  await setDoc(command(a,ownerUid,tUid,cmdId),daily(adminUid,dId,cmdId));

  let read=await getDocFromServer(command(t,ownerUid,tUid,cmdId));
  assert.equal(read.metadata.fromCache,false);
  assert.equal(read.data().actor_uid,adminUid);
  assert.equal(read.data().command.payload.minutes,30);
  await deny(getDocFromServer(command(t2,ownerUid,tUid,cmdId)));
  const ack={received_at:serverTimestamp(),receipt:{
    schema_version:1,command_id:cmdId,device_id:dId,status:'applied',policy_revision:0,finished_at:currentSecond(),reason:'ok'
  }};
  // Fixture ACK tests ownership of a receipt doc, not actual Android command execution.
  await deny(setDoc(receipt(a,ownerUid,tUid,cmdId),ack));
  await setDoc(receipt(t,ownerUid,tUid,cmdId),ack);
  read=await getDocFromServer(receipt(p,ownerUid,tUid,cmdId));
  assert.equal(read.data().receipt.status,'applied');
  await setDoc(snapshot(t,ownerUid,tUid),{
    updated_at:serverTimestamp(),local_date:'2026-12-30',used_seconds:100,remaining_seconds:4800,
    policy_revision:1,manual_lock:false
  });
  assert.equal((await getDocFromServer(snapshot(a,ownerUid,tUid))).data().remaining_seconds,4800);
  await deny(getDocFromServer(snapshot(o,ownerUid,tUid)));
  await updateDoc(member(p,ownerUid,adminUid),{active:false});
  const cmd2=randomUUID();
  await deny(setDoc(command(a,ownerUid,tUid,cmd2),daily(adminUid,dId,cmd2)));
  assert.equal((await getDocFromServer(member(t,ownerUid,adminUid))).data().active,false);
  await updateDoc(device(p,ownerUid,tUid),{active:false});
  await deny(getDocFromServer(command(t,ownerUid,tUid,cmdId)));
  const cmd3=randomUUID();
  await deny(setDoc(command(p,ownerUid,tUid,cmd3),daily(ownerUid,dId,cmd3)));
  assert.equal((await getDocFromServer(device(t2,ownerUid,t2Uid))).data().active,true);
});

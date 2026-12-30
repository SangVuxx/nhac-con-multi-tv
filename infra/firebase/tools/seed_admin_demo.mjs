// Only for an isolated, running demo suite. No production fallback.
import {randomUUID} from 'node:crypto';
import {initializeApp, deleteApp} from 'firebase/app';
import {getAuth, connectAuthEmulator, createUserWithEmailAndPassword,
  sendEmailVerification, applyActionCode, reload, getIdToken, signInAnonymously} from 'firebase/auth';
import {getFirestore, connectFirestoreEmulator, doc, setDoc, writeBatch,
  serverTimestamp, Timestamp, terminate} from 'firebase/firestore';

const project = 'demo-nhac-con-multi-tv';
if (process.env.FIRESTORE_EMULATOR_HOST !== '127.0.0.1:8080' ||
    process.env.FIREBASE_AUTH_EMULATOR_HOST !== '127.0.0.1:9099') {
  throw new Error('Both loopback demo emulators required; no production fallback.');
}
const sessions = [];
function session() {
  const app = initializeApp({projectId: project, apiKey: 'demo-test-only'}, randomUUID());
  const auth = getAuth(app);
  connectAuthEmulator(auth, 'http://127.0.0.1:9099', {disableWarnings:true});
  const db = getFirestore(app);
  connectFirestoreEmulator(db, '127.0.0.1', 8080);
  const result = {app, auth, db};
  sessions.push(result);
  return result;
}
try {
  const parent = session();
  const email = 'demo-' + randomUUID() + '@example.test';
  const password = 'DemoOnly-' + randomUUID();
  const {user} = await createUserWithEmailAndPassword(parent.auth, email, password);
  await sendEmailVerification(user);
  const response = await fetch('http://127.0.0.1:9099/emulator/v1/projects/' + project + '/oobCodes');
  if (!response.ok) throw new Error('Demo Auth verification unavailable');
  const codes = (await response.json()).oobCodes;
  const code = codes.find(x => x.email === email && x.requestType === 'VERIFY_EMAIL');
  if (!code) throw new Error('Missing demo verification code');
  await applyActionCode(parent.auth, code.oobCode);
  await reload(user);
  if (!user.emailVerified) throw new Error('Demo email not verified');
  await getIdToken(user, true);
  const family = doc(parent.db, 'families', user.uid);
  await setDoc(family, {schema_version: 1, name:'Gia đình demo', created_at: serverTimestamp()});
  const day = new Date().toISOString().slice(0,10);
  for (const [name, used, remaining] of [['TV phòng khách', 1800, 3600], ['TV phòng ngủ', 3000, 1200]]) {
    const tv = session();
    const {user:tvUser} = await signInAnonymously(tv.auth);
    const id = randomUUID();
    await setDoc(doc(parent.db, 'families', user.uid, 'enrollments', tvUser.uid),
      {device_id:id, created_at:serverTimestamp(), expires_at:Timestamp.fromMillis(Date.now()+90_000)});
    const batch = writeBatch(tv.db);
    batch.set(doc(tv.db,'tvBindings',tvUser.uid), {family_uid:user.uid, device_id:id});
    batch.set(doc(tv.db,'families',user.uid,'devices',tvUser.uid),
      {device_id:id,name,active:true,created_at:serverTimestamp()});
    await batch.commit();
    await setDoc(doc(tv.db,'families',user.uid,'devices',tvUser.uid,'state','current'),
      {updated_at:serverTimestamp(), local_date:day, used_seconds:used,
       remaining_seconds:remaining, policy_revision:0, manual_lock:false});
  }
  console.log('Created two independent mock TVs in demo emulator. No actual controller or receipt.');
  console.log('Disposable DEMO email:', email);
  console.log('Disposable DEMO password:', password);
} finally {
  await Promise.allSettled(sessions.map(async ({app,db})=>{await terminate(db);await deleteApp(app);}));
}

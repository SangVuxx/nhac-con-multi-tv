// Development only: this adapter may only be used against the demo project.
import 'package:cloud_firestore/cloud_firestore.dart';
import 'package:firebase_auth/firebase_auth.dart';
import 'domain.dart';

class FirebaseAdmin {
  FirebaseAdmin(this.auth, this.db) {
    if (auth.app.options.projectId != 'demo-nhac-con-multi-tv' ||
        db.app.options.projectId != 'demo-nhac-con-multi-tv') {
      throw StateError('Production Admin access is disabled');
    }
  }
  final FirebaseAuth auth;
  final FirebaseFirestore db;

  User _parent() {
    final user = auth.currentUser;
    if (user == null || user.isAnonymous || !user.emailVerified) {
      throw StateError('Verify parent email first');
    }
    return user;
  }

  DocumentReference<Map<String, dynamic>> _family(String family) =>
      db.collection('families').doc(firebaseUid(family));

  Future<void> createFamily(String name) async {
    final user = _parent();
    final value = name.trim();
    if (value.isEmpty || value.length > 80) throw const FormatException('Invalid family name');
    final ref = _family(user.uid);
    final snap = await ref.get(const GetOptions(source: Source.server));
    if (!snap.exists) {
      await ref.set({'schema_version': 1, 'name': value, 'created_at': FieldValue.serverTimestamp()});
    }
  }

  Future<List<TvDevice>> devices(String family) async {
    _parent();
    final ref = _family(family);
    final data = await ref.collection('devices').limit(50)
        .get(const GetOptions(source: Source.server));
    if (data.metadata.isFromCache || data.metadata.hasPendingWrites) {
      throw StateError('Live devices required');
    }
    final result = <TvDevice>[];
    for (final doc in data.docs) {
      final value = doc.data();
      TvSnapshot? state;
      final active = value['active'] == true;
      if (active) {
        final snap = await doc.reference.collection('state').doc('current')
            .get(const GetOptions(source: Source.server));
        final s = snap.data();
        if (s != null && s['updated_at'] is Timestamp &&
            !snap.metadata.isFromCache && !snap.metadata.hasPendingWrites) {
          state = TvSnapshot.decode(s, (s['updated_at'] as Timestamp).toDate());
        }
      }
      result.add(TvDevice(uid: doc.id, deviceId: value['device_id'] as String,
          name: value['name'] as String, active: active, snapshot: state));
    }
    return result;
  }

  Future<void> send(String family, TvDevice tv, DailyCommand command) async {
    final user = _parent();
    if (!tv.active || command.deviceId != tv.deviceId ||
        tv.snapshot?.day != command.targetDay) throw StateError('Wrong TV target');
    // One immutable document per generated command ID. Success is only queued.
    await _family(family).collection('devices').doc(tv.uid)
        .collection('commands').doc(command.id).set({
      'actor_uid': user.uid, 'created_at': FieldValue.serverTimestamp(),
      'command': command.toWire(),
    });
  }

  Future<Delivery> receipt(String family, TvDevice tv, DailyCommand command) async {
    _parent();
    if (tv.deviceId != command.deviceId) throw StateError('Wrong TV target');
    final snap = await _family(family).collection('devices').doc(tv.uid)
        .collection('receipts').doc(command.id).get(const GetOptions(source: Source.server));
    if (snap.metadata.isFromCache || snap.metadata.hasPendingWrites) {
      throw StateError('Server-confirmed receipt required');
    }
    if (!snap.exists) return Delivery.waiting;
    final data = snap.data()!;
    if (data['received_at'] is! Timestamp) throw const FormatException('Invalid server timestamp');
    return decodeReceipt(command, data);
  }
}

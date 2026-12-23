import test from 'node:test';
import assert from 'node:assert/strict';
import { attendanceResult, duration, eventTime, range, label, proposedInstant } from '../src/pages/my-attendance/format.ts';
import { displayedPeriod, selectPeriod } from '../src/pages/my-attendance/overview.ts';
import { historyRows, recordedShiftSeconds } from '../src/pages/my-attendance/historyRows.ts';
import { networkStatus, pendingCheckinKeys, readPendingCheckin, storePendingCheckin, unconfirmedCheckin } from '../src/pages/my-attendance/checkin.ts';
import { ApiRequestError } from '../src/api/client.ts';
test('a timeout or unreadable success keeps the retry key, a rejected check-in does not', () => {
  for (const status of [408, 200, 201]) {
    assert.equal(unconfirmedCheckin(new ApiRequestError(status)), true);
  }
  assert.equal(unconfirmedCheckin(new ApiRequestError(409)), false);
});

test('attendance timestamps use business timezone and 24 hour time', () => {
  assert.equal(eventTime('2026-12-14T06:00:00Z'), '13:00');
  assert.equal(eventTime('2026-12-13T17:00:00Z'), '00:00');
  assert.equal(eventTime('2026-12-13T17:00:00Z', 'UTC'), '17:00');
  assert.equal(eventTime(null), '—');
});
test('unknown duration and result do not become zero or absent', () => {
  assert.equal(duration(null), 'Chưa có dữ liệu');
  assert.equal(duration(5400), '1 giờ 30 phút');
  assert.equal(label(null), 'Chưa có kết quả');
  assert.equal(attendanceResult('INCOMPLETE'), 'Chưa có kết quả');
  assert.equal(attendanceResult('EXCUSED_LEAVE'), 'Nghỉ được duyệt');
  assert.equal(recordedShiftSeconds({ completion: 'INCOMPLETE', normalWorkingSeconds: 0 }), null);
  assert.equal(recordedShiftSeconds({ completion: 'NO_ATTENDANCE', normalWorkingSeconds: 0 }), 0);
});
test('history combines date or shift search with source-backed statuses and keeps chronological order', () => {
  const morning = { slot: 'MORNING_SHIFT' };
  const afternoon = { slot: 'AFTERNOON_SHIFT' };
  const shifts = [afternoon, morning];
  const data = {
    businessDate: '2026-12-18',
    days: [
      { workDate: '2026-12-12', shifts: [morning], attendance: { status: 'NOT_CALCULATED' } },
      { workDate: '2026-12-19', shifts },
      { workDate: '2026-12-18', shifts, attendance: { status: 'CALCULATED', calculation: { results: [
        { slot: morning.slot, completion: 'INCOMPLETE', presence: null, lateViolation: true },
        { slot: afternoon.slot, completion: 'NO_ATTENDANCE', requirement: 'NOT_REQUIRED' },
      ] } } },
    ],
  };
  const filters = { search: '', slot: '', status: '' };
  const keys = options => historyRows(data, { ...filters, ...options }).map(row => [row.day.workDate, row.shift.slot]);
  assert.deepEqual(keys(), [
    ['2026-12-18', morning.slot], ['2026-12-18', afternoon.slot], ['2026-12-12', morning.slot],
  ]);
  assert.deepEqual(keys({ search: 'ca sang', status: 'LATE' }), [['2026-12-18', morning.slot]]);
  assert.deepEqual(keys({ search: '18/12/2026', slot: afternoon.slot, status: 'NOT_REQUIRED' }),
    [['2026-12-18', afternoon.slot]]);
  assert.deepEqual(keys({ search: '2026-12-12', status: 'NOT_CALCULATED' }), [['2026-12-12', morning.slot]]);
  assert.deepEqual(keys({ status: 'ABSENT' }), []);
});
test('network status is independent of browser proof and uses server blockers', () => {
  assert.equal(networkStatus(), 'Chưa xác minh');
  assert.equal(networkStatus({ ready: false, blockers: ['DEVICE_PROOF_MISSING'], activeDeviceId: 1 }), 'Được phép');
  assert.equal(networkStatus({ ready: false, blockers: ['NETWORK_NOT_ALLOWED'], activeDeviceId: 1 }), 'Ngoài mạng được phép');
  assert.equal(networkStatus({ ready: false, blockers: ['NETWORK_AMBIGUOUS'], activeDeviceId: 1 }), 'Cấu hình mạng chồng lấn');
});
test('check-in retries are isolated by account, device, date and event', () => {
  const values = new Map();
  globalThis.sessionStorage = {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
    removeItem: key => values.delete(key),
  };
  const workDate = '2026-12-18', deviceId = 5;
  const keys = { CHECK_IN: crypto.randomUUID(), CHECK_OUT: crypto.randomUUID() };
  storePendingCheckin(4, 8, { workDate, deviceId, keys });
  const saved = readPendingCheckin(4, 8);
  assert.deepEqual(pendingCheckinKeys(saved, workDate, deviceId), keys);
  assert.deepEqual(pendingCheckinKeys(saved, '2026-12-19', deviceId), {});
  assert.deepEqual(pendingCheckinKeys(saved, workDate, 6), {});
  assert.equal(readPendingCheckin(4, 9), null);
  storePendingCheckin(4, 8, { workDate, deviceId, keys: {} });
  assert.equal(readPendingCheckin(4, 8), null);
  assert.equal(unconfirmedCheckin(new ApiRequestError(0)), true);
  assert.equal(unconfirmedCheckin(new ApiRequestError(502)), true);
  assert.equal(unconfirmedCheckin(new ApiRequestError(403)), false);
});
test('attendance range preserves inclusive dates and API exclusive upper bound', () => {
  assert.deepEqual(range('2028-02-29', '2028-03-01'), {from:'2028-02-29',to:'2028-03-02'});
  assert.throws(() => range('2026-12-15','2026-12-14'));
  assert.throws(() => range('2026-01-01','2027-01-02'));
  assert.throws(() => range('9999-12-31', '9999-12-31'), /ngoài phạm vi/);
});
test('overview uses actual cycle boundaries and retains the selected period identity', () => {
  const current = { id: 11, startDate: '2027-01-26', endDate: '2027-02-25', state: 'OPEN' };
  const finalized = { ...current, id: 12, state: 'FINALIZED' };
  const selection = selectPeriod(finalized);
  assert.deepEqual(selection.dates, { from: '2027-01-26', to: '2027-02-26' });
  const response = { ...selection.dates, businessDate: '2027-02-04', periods: [current, finalized] };
  assert.equal(displayedPeriod(response), current);
  assert.equal(displayedPeriod(response, selection), finalized);
  assert.equal(displayedPeriod(response, { ...selection, id: 99 }), undefined);
  assert.equal(displayedPeriod(response, { kind: 'custom', dates: selection.dates }), undefined);
  assert.equal(displayedPeriod({ ...response, businessDate: '2027-02-26' }), undefined);
});
test('missing attendance input uses source offset rather than browser timezone',()=>{
  assert.equal(proposedInstant('2027-01-04','00:00','+07:00'),'2027-01-03T17:00:00.000Z');
  assert.equal(proposedInstant('2027-01-04','12:00','+07:00'),'2027-01-04T05:00:00.000Z');
  assert.equal(proposedInstant('2027-01-04','13:00','+07:00'),'2027-01-04T06:00:00.000Z');
  assert.throws(()=>proposedInstant('2027-02-29','13:00','+07:00'));
  assert.throws(()=>proposedInstant('2027-01-04','24:00','+07:00'));
});

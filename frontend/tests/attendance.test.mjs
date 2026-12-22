import test from 'node:test';
import assert from 'node:assert/strict';
import { duration, eventTime, range, label, proposedInstant } from '../src/pages/my-attendance/format.ts';
test('attendance timestamps use business timezone and 24 hour time', () => {
  assert.equal(eventTime('2026-12-14T06:00:00Z'), '13:00');
  assert.equal(eventTime('2026-12-13T17:00:00Z'), '00:00');
  assert.equal(eventTime(null), '—');
});
test('unknown duration and result do not become zero or absent', () => {
  assert.equal(duration(null), 'Chưa có dữ liệu');
  assert.equal(duration(5400), '1 giờ 30 phút');
  assert.equal(label(null), 'Chưa có kết quả');
});
test('attendance range preserves inclusive dates and API exclusive upper bound', () => {
  assert.deepEqual(range('2028-02-29', '2028-03-01'), {from:'2028-02-29',to:'2028-03-02'});
  assert.throws(() => range('2026-12-15','2026-12-14'));
  assert.throws(() => range('2026-01-01','2027-01-02'));
});
test('missing attendance input uses source offset rather than browser timezone',()=>{
  assert.equal(proposedInstant('2027-01-04','00:00','+07:00'),'2027-01-03T17:00:00.000Z');
  assert.equal(proposedInstant('2027-01-04','12:00','+07:00'),'2027-01-04T05:00:00.000Z');
  assert.equal(proposedInstant('2027-01-04','13:00','+07:00'),'2027-01-04T06:00:00.000Z');
  assert.throws(()=>proposedInstant('2027-02-29','13:00','+07:00'));
  assert.throws(()=>proposedInstant('2027-01-04','24:00','+07:00'));
});

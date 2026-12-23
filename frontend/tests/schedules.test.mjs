import test from 'node:test'
import assert from 'node:assert/strict'
import { rangeForApi } from '../src/pages/schedules/dates.ts'
import { firstWorkHoursConflict, shiftRevisionOn, weeklyHours } from '../src/pages/schedules/weekly.ts'
import { assignmentOn } from '../src/pages/schedules/assignment.ts'
import { adjacentMonth, calendarMonth } from '../src/pages/schedules/calendarMonth.ts'
import { checkInclusions, readCycleRule } from '../src/pages/attendance/cycleRules.ts'
import { postLoginPath } from '../src/routes/navigation.ts'

test('assignment lookup respects a one-day leap date and gaps between schedules', () => {
  const leap = { effectiveFrom: '2028-02-29', effectiveTo: '2028-03-01' }
  const later = { effectiveFrom: '2028-03-03', effectiveTo: null }
  const rows = [later, leap]
  assert.equal(assignmentOn(rows, '2028-02-29'), leap)
  assert.equal(assignmentOn(rows, '2028-03-01'), undefined)
  assert.equal(assignmentOn(rows, '2028-03-02'), undefined)
  assert.equal(assignmentOn(rows, '2028-03-03'), later)
})

test('assignment deep link requires organization scope on the assignment grant itself', () => {
  const path = '/work-schedules?tab=assign'
  const permission = 'attendance.manage_assignment'
  const employeeView = { permission: 'employee.view', scope: 'ORGANIZATION' }
  for (const scope of ['SELF', 'TEAM', 'DEPARTMENT']) {
    assert.equal(postLoginPath(path, [{ permission, scope }, employeeView]), '/dashboard')
  }
  assert.equal(postLoginPath(path, [{ permission: 'attendance.manage_assignment_protected', scope: 'ORGANIZATION' }]), '/dashboard')
  assert.equal(postLoginPath(path, [{ permission, scope: 'ORGANIZATION' }, employeeView]), path)
})

test('inclusive selection becomes a half-open API interval across leap days and years',()=>{
 assert.deepEqual(rangeForApi('2028-02-29','2028-02-29'),{from:'2028-02-29',to:'2028-03-01'})
 assert.equal(rangeForApi('2028-01-01','2028-12-31').to,'2029-01-01')
 assert.throws(()=>rangeForApi('2028-01-02','2028-01-01'))
 assert.throws(()=>rangeForApi('2028-01-01','2029-01-01'))
})
test('schedule management needs its own grant and scope',()=>{
 const path='/work-schedules'
 const grant={permission:'attendance.manage_schedule',scope:'TEAM'}
 assert.equal(postLoginPath(path,[grant,{permission:'attendance.view',scope:'ORGANIZATION'}]),'/dashboard')
 assert.equal(postLoginPath(path,[{...grant,scope:'ORGANIZATION'}]),path)
})

test('weekly hours use slot intervals and exclude the break between shifts', () => {
  const morning = { weekday: 1, slot: 'MORNING_SHIFT', shiftId: 1 }
  const afternoon = { weekday: 1, slot: 'AFTERNOON_SHIFT', shiftId: 2 }
  const days = [afternoon, morning, { ...morning, weekday: 6 }]
  const intervals = new Map([
    [1, { startTime: '08:30', endTime: '12:00' }],
    [2, { startTime: '13:00', endTime: '17:30' }],
  ])
  assert.deepEqual(weeklyHours(days, intervals), { daily: [12600, 28800], weekly: 41400 })
  assert.deepEqual(weeklyHours([], new Map()), { daily: [], weekly: 0 })
  assert.equal(weeklyHours(days, new Map([[1, intervals.get(1)]])), null)
  assert.equal(weeklyHours(days, new Map([
    [1, intervals.get(1)],
    [2, { startTime: '11:59:59.999999', endTime: '17:30' }],
  ])), null)
})

test('equal daily totals count every working day without adding the midday break', () => {
  const days = [1, 2, 3, 4, 5, 6].flatMap(weekday => [
    { weekday, slot: 'MORNING_SHIFT', shiftId: 1 },
    { weekday, slot: 'AFTERNOON_SHIFT', shiftId: 2 },
  ])
  const intervals = new Map([
    [1, { startTime: '08:00', endTime: '12:00' }],
    [2, { startTime: '13:30', endTime: '17:30' }],
  ])
  assert.deepEqual(weeklyHours(days, intervals), { daily: [28800], weekly: 172800 })
})

test('a zero-length or overnight shift cannot contribute a weekly total', () => {
  const days = [{ weekday: 6, slot: 'AFTERNOON_SHIFT', shiftId: 2 }]
  for (const endTime of ['17:00', '01:00']) {
    assert.equal(weeklyHours(days, new Map([[2, { startTime: '17:00', endTime }]])), null)
  }
})

test('choosing a shift revision treats the ending day as exclusive', () => {
  const prior = { id: 1, effectiveFrom: '2026-12-01', effectiveTo: '2026-12-18' }
  const next = { id: 2, effectiveFrom: '2026-12-18', effectiveTo: null }
  assert.equal(shiftRevisionOn({ revisions: [prior, next] }, '2026-12-17'), prior)
  assert.equal(shiftRevisionOn({ revisions: [prior, next] }, '2026-12-18'), next)
  assert.equal(shiftRevisionOn({ revisions: [prior, next] }, '2026-11-30'), undefined)
  assert.equal(shiftRevisionOn({ revisions: [{ ...prior, effectiveTo: null }, next] }, '2026-12-18'), undefined)
})

test('work-hour validation checks later revisions and the scheduled weekday', () => {
  const days = [
    { weekday: 1, slot: 'MORNING_SHIFT', shiftId: 1 },
    { weekday: 1, slot: 'AFTERNOON_SHIFT', shiftId: 2 },
  ]
  const morning = { effectiveFrom: '2026-12-21', effectiveTo: '2026-12-28', startTime: '08:00', endTime: '13:00' }
  const afternoon = { effectiveFrom: '2026-12-21', effectiveTo: null, startTime: '13:00', endTime: '17:00' }
  const change = { ...morning, effectiveFrom: '2026-12-28', effectiveTo: '2027-01-04', endTime: '13:00:00.000001' }
  assert.equal(firstWorkHoursConflict(days, new Map([[1, [morning]], [2, [afternoon]]])), null)
  const revisions = new Map([[1, [morning, change]], [2, [afternoon]]])
  assert.deepEqual(firstWorkHoursConflict(days, revisions, '2026-12-21'), {
    weekday: 1,
    workDate: '2026-12-28',
  })
  assert.equal(firstWorkHoursConflict(days, revisions, '2026-12-29'), null)
  assert.equal(firstWorkHoursConflict(days, revisions, '2027-01-04'), null)
  const reversed = new Map([[1, [{ ...morning, startTime: '18:00', endTime: '20:00' }]], [2, [afternoon]]])
  assert.equal(firstWorkHoursConflict(days, reversed)?.workDate, '2026-12-21')
})

test('the predecessor schedule changes on the exclusive end date', () => {
  const prior = { id: 12, effectiveFrom: '2026-12-18', effectiveTo: '2026-12-29' }
  const next = { id: 13, effectiveFrom: '2026-12-29', effectiveTo: null }
  assert.equal(assignmentOn([prior, next], '2026-12-17'), undefined)
  assert.equal(assignmentOn([prior, next], '2026-12-28'), prior)
  assert.equal(assignmentOn([prior, next], '2026-12-29'), next)
})

test('holiday month uses inclusive dates and a Monday-first grid', () => {
  const leap = calendarMonth('2028-02')
  assert.equal(leap.from, '2028-02-01')
  assert.equal(leap.to, '2028-02-29')
  assert.deepEqual(leap.weeks[0].slice(0, 3), [null, '2028-02-01', '2028-02-02'])
  assert.equal(leap.weeks.flat().filter(Boolean).length, 29)
  assert.equal(calendarMonth('2026-11').weeks[0][6], '2026-11-01')
  assert.equal(calendarMonth('0001-02').to, '0001-02-28')
  assert.equal(adjacentMonth('2026-12', 1), '2027-01')
  assert.equal(adjacentMonth('0001-01', -1), '0001-01')
})

test('a six-week holiday grid keeps the last day and excludes adjacent months', () => {
  const { weeks } = calendarMonth('2026-11')
  assert.deepEqual(weeks[5], ['2026-11-30', null, null, null, null, null, null])
  assert.deepEqual(weeks.flat().filter(Boolean),
    Array.from({ length: 30 }, (_, i) => '2026-11-' + String(i + 1).padStart(2, '0')))
})

test('cycle coverage accepts adjacent periods and rejects overlap or coverage outside the cycle', () => {
  const first = { scheduleId: 10, effectiveFrom: '2027-01-26', effectiveTo: '2027-02-26' }
  const next = { scheduleId: 10, effectiveFrom: '2027-02-26', effectiveTo: '2027-03-26' }
  assert.doesNotThrow(() => checkInclusions('2027-01-26', '2027-03-26', [next, first]))
  assert.throws(() => checkInclusions('2027-01-26', '2027-03-26',
    [first, { ...next, effectiveFrom: '2027-02-25' }]), /chồng/)
  assert.throws(() => checkInclusions('2027-01-26', '2027-03-26',
    [first, { ...next, effectiveTo: null }]), /nằm trong/)
  assert.throws(() => checkInclusions('2027-01-26', null, [{ ...first, effectiveTo: first.effectiveFrom }]), /sau/)
})

test('cycle day rule distinguishes a 26–25 cycle from a same-month inversion', () => {
  const rule = { code: ' QA-CYCLE ', startDay: '26', endDay: '25' }
  assert.deepEqual(readCycleRule({ ...rule, endMonthOffset: '1' }),
    { code: 'QA-CYCLE', startDay: 26, endDay: 25, endMonthOffset: 1 })
  assert.throws(() => readCycleRule({ ...rule, endMonthOffset: '0' }), /cùng tháng/)
})

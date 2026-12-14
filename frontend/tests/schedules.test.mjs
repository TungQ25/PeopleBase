import test from 'node:test'
import assert from 'node:assert/strict'
import { rangeForApi } from '../src/pages/schedules/dates.ts'
import { postLoginPath } from '../src/routes/navigation.ts'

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

import test from 'node:test';
import assert from 'node:assert/strict';
import {canOpenRoute} from '../src/routes/permissions.ts';
import {postLoginPath, navigationTitle} from '../src/routes/navigation.ts';

const organization=[{permission:'organization.view',scope:'ORGANIZATION',source:'Approved organization reader'}];
test('Organization detail requires its own catalog grant, independent of employee read scope',()=>{
  assert.equal(canOpenRoute([{permission:'employee.view',scope:'ORGANIZATION',source:'Employee catalog'}],'departments'),true);
  assert.equal(canOpenRoute([{permission:'employee.view',scope:'ORGANIZATION',source:'Employee catalog'}],'organizationDetail'),false);
  assert.equal(canOpenRoute(organization,'organizationDetail'),true);
});
test('Approved Organization details restore after login and retain catalog sidebar bindings',()=>{
  for(const path of ['/departments/2','/departments/2/teams/3','/positions/4']) {
    assert.equal(postLoginPath(path,organization),path);
    assert.equal(postLoginPath(path,[]),'/dashboard');
  }
  assert.equal(navigationTitle('/departments/2',organization),'Chi tiết phòng ban và nhóm');
  assert.equal(navigationTitle('/positions/4',organization),'Chi tiết chức danh');
});

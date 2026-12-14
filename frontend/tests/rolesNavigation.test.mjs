import {test} from 'node:test';
import assert from 'node:assert/strict';
import {navigationItems,navigationState,postLoginPath} from '../src/routes/navigation.ts';
const roles=navigationItems.find(i=>i.id==='roles');
const read=[{permission:'role.view',scope:'ORGANIZATION',source:'CUSTOM_VALID_SOURCE'}];
test('UI36 stays in the existing access navigation and uses independent read authority',()=>{
 assert.equal(roles.to,'/access');assert.equal(roles.uiId,'UI-36');assert.equal(roles.availability,'implemented');assert.equal(navigationState(read,roles),'enabled');
 for(const grants of [[],[{permission:'role.configure',scope:'ORGANIZATION'}],[{permission:'role.view',scope:'TEAM'},{permission:'account.view',scope:'ORGANIZATION'}]])assert.equal(navigationState(grants,roles),'hidden');
});
test('Role detail/configuration and reference routes restore only internal read-authorized URLs',()=>{
 for(const path of ['/access/new','/access/catalog','/access/matrix','/access/scopes','/access/audit','/access/1','/access/12/edit','/access/12/permissions']){assert.equal(postLoginPath(path,read),path);assert.equal(postLoginPath(path,[]),'/dashboard');}
 for(const path of ['/access/0','/access/-1','/access/1/delete','//access/new','/access/1\\edit','/access/OWNER'])assert.equal(postLoginPath(path,read),'/dashboard');
});

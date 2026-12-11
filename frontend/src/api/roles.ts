import {request} from "./client";
import type {DataScope, RoleDefinition} from "../types";
export interface RoleView extends RoleDefinition {revision:string;canConfigure:boolean;visibleAccountCount:number|null}
export interface RolePermission {code:string;name:string;module:string;description:string|null;active:boolean;editable:boolean}
export interface RolePage<T> {items:T[];total:number;page:number;size:number}
export interface RoleWorkspace {roles:RoleView[];permissions:RolePermission[];scopeOptions:DataScope[];canCreate:boolean}
export interface RoleDirectory {roles:RolePage<RoleView>;summary:{total:number;active:number;inactive:number;permissions:number};canCreate:boolean;scopeOptions:DataScope[]}
export interface RoleMember {accountId:number;username:string;fullName:string|null;employeeId:number|null;employeeCode:string|null}
export interface RoleHistory {id:number;account:RoleMember;validFrom:string;validTo:string|null;grantedBy:string;revokedBy:string|null;hrAppointmentId:number|null;reason:string;roleActive:boolean}
export interface RoleAudit {id:number;occurredAt:string;actor:string;roleId:number;role:string;action:string;before:Record<string,string>;after:Record<string,string>;reason:string}
export interface RoleDraft {code:string;name:string;description:string|null;scope:DataScope;active:boolean;permissions:string[];version?:number;reason:string}
const query=(filters:Record<string,string|number>)=>new URLSearchParams(Object.entries(filters).filter(([,v])=>v!=="").map(([k,v])=>[k,String(v)]));
export const rolesApi={
  workspace:()=>request<RoleWorkspace>("/api/access/roles/workspace"),
  directory:(filters:Record<string,string|number>)=>request<RoleDirectory>(`/api/access/roles?${query(filters)}`),
  members:(id:number,page:number)=>request<RolePage<RoleMember>>(`/api/access/roles/${id}/members?page=${page}&size=10`),
  history:(id:number,page:number)=>request<RolePage<RoleHistory>>(`/api/access/roles/${id}/history?page=${page}&size=10`),
  audit:(filters:Record<string,string|number>)=>request<RolePage<RoleAudit>>(`/api/access/roles/audit?${query(filters)}`),
  save:(id:number|undefined,draft:RoleDraft,revision?:string)=>request<RoleDefinition>(id?`/api/access/roles/${id}/configuration`:"/api/access/roles",{method:id?"PUT":"POST",body:JSON.stringify(id?{revision,role:draft}:draft)}),
};

package com.peoplebase.api.payroll.finance;

import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
class FinanceQueryService {
    private final FinanceStore store;
    private final FinanceAccess access;
    private final FinanceBusinessTime time;
    private final FinanceView view;
    public List<Map<String,Object>> list(Long period,Authentication actor){
        var initial=access.require(access.live(actor),FinanceAccess.VIEW);var date=time.begin();
        var visible=new ArrayList<Map<String,Object>>();
        for(var slip:store.selected(period)){
            try{access.slip(initial,FinanceAccess.VIEW,slip,date.date(),false);visible.add(slip);}
            catch(AccessDeniedException outside){/* Scope-filter before returning names or money. */}
        }
        var live=access.live(actor);var result=new ArrayList<Map<String,Object>>();
        for(var slip:visible){
            access.slip(live,FinanceAccess.VIEW,slip,date.date(),false);long id=store.number(slip,"id");String before=view.version(id);
            result.add(view.summary(slip));view.expected(id,before);
        }
        for(var row:result)view.expected(store.number(row,"id"),(String)row.get("version"));
        time.recheck(date);return List.copyOf(result);
    }
    public Map<String,Object> detail(long id,Authentication actor){
        var a=access.require(access.live(actor),FinanceAccess.VIEW);var date=time.begin();var slip=store.slip(id,false);
        access.slip(a,FinanceAccess.VIEW,slip,date.date(),false);
        String before=view.version(id);var result=view.detail(a,slip,date);view.expected(id,before);
        access.slip(access.live(actor),FinanceAccess.VIEW,slip,date.date(),false);time.recheck(date);return result;
    }
}

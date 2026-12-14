package com.peoplebase.api.payroll.repository;

import com.peoplebase.api.common.exception.ConflictException;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

@Repository
@RequiredArgsConstructor
@Transactional(propagation=Propagation.MANDATORY)
public class PayrollCommandStore {
    private final JdbcTemplate jdbc;
    private static final JsonMapper JSON=JsonMapper.builder().build();
    public <T> Optional<T> replay(UUID key,long period,long actor,String operation,Object payload,Class<T> type) {
        return jdbc.query("""
                select result::text,period_id=? and actor_id=? and operation=? and payload=?::jsonb
                from payroll_run_commands where request_key=?
                """,(rs,n)->{
            if(!rs.getBoolean(2)) throw new ConflictException("Mã yêu cầu đã được dùng với dữ liệu hoặc người khác.");
            return JSON.readValue(rs.getString(1),type);
        },period,actor,operation,JSON.writeValueAsString(payload),key).stream().findFirst();
    }
    public void record(UUID key,long period,long actor,String operation,Object payload,Object result) {
        jdbc.update("insert into payroll_run_commands(request_key,period_id,actor_id,operation,payload,result) values (?,?,?,?,?::jsonb,?::jsonb)",
                key,period,actor,operation,JSON.writeValueAsString(payload),JSON.writeValueAsString(result));
    }
}

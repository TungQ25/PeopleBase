package com.peoplebase.api.payroll.service;

import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.ResourceNotFoundException;
import com.peoplebase.api.auth.service.AuthorizationService;
import com.peoplebase.api.payroll.dto.PayComponentCatalogDtos.*;
import com.peoplebase.api.payroll.dto.PayComponentResponse;
import com.peoplebase.api.payroll.entity.PayComponent;
import com.peoplebase.api.payroll.enums.*;
import com.peoplebase.api.payroll.repository.PayrollPolicyRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PayComponentService {
    private final CompensationFoundation access;
    private final PayrollFoundation payroll;
    private final PayrollPolicyRepository components;
    private final JdbcTemplate jdbc;

    private static final Display DEFAULT_DISPLAY = new Display(null,0,null,null);

    public List<PayComponentResponse> list(PayComponentType direction, PayCalculationMethod method,
                                           Boolean rateBased, String username) {
        access.requireCatalogAccess(username);
        return components.findAllByOrderByCodeAsc().stream()
                .filter(c -> direction == null || direction == c.getDirection())
                .filter(c -> method == null || method == c.getCalculationMethod())
                .filter(c -> rateBased == null || rateBased.equals(c.getRateBased()))
                .map(PayComponentService::response)
                .toList();
    }

    public PayComponentResponse detail(String code, String username) {
        access.requireCatalogAccess(username);
        if (!code.matches("[A-Z][A-Z0-9_]{0,29}"))
            throw new BusinessRuleException("Mã thành phần lương không hợp lệ.");
        return components.findById(code).map(PayComponentService::response)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy thành phần lương."));
    }

    public List<Entry> catalog(String username) {
        access.requireCatalogAccess(username);
        var display = jdbc.query("""
                select distinct on (component_code) component_code,display_name,revision,changed_at,reason
                from pay_component_display_versions order by component_code,revision desc
                """,rs -> {
            var names = new HashMap<String, Display>();
            while (rs.next()) names.put(rs.getString("component_code"),display(rs));
            return names;
        });
        return components.findAllByOrderByCodeAsc().stream()
                .map(component -> new Entry(response(component),display.getOrDefault(component.getCode(),DEFAULT_DISPLAY)))
                .toList();
    }

    public Entry presentation(String code,String username) {
        return new Entry(detail(code,username),currentDisplay(code));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Entry rename(String code,String tag,Rename input,String username) {
        var proof = access.lockCatalog(username);
        var component = detail(code,username);
        // Lock the fixed catalog row, including the first change when there is no display row to lock.
        jdbc.queryForObject("select code from pay_components where code=? for update",String.class,code);
        var before = currentDisplay(code);
        if (!before.tag().equals(tag)) throw new ConflictException("Tên khoản trả đã thay đổi. Tải phiên bản mới trước khi lưu.");
        var name = input.name().strip();
        var reason = input.reason().strip();
        if (name.isBlank() || reason.isBlank() || name.codePoints().anyMatch(Character::isISOControl))
            throw new BusinessRuleException("Nhập tên hiển thị hợp lệ và lý do thay đổi.");
        if (name.equals(before.name())) return new Entry(component,before);
        long id = jdbc.queryForObject("""
                insert into pay_component_display_versions(component_code,revision,display_name,changed_by_id,reason)
                values (?,?,?,?,?) returning id
                """,Long.class,code,before.revision()+1,name,proof.actorId(),reason);
        if (!proof.equals(access.lockCatalog(username))) throw AuthorizationService.denied();
        payroll.recordAudit(proof.actorId(),"PAY_COMPONENT_RENAME","PayComponentDisplayVersion",id,reason,
                Map.of("revision",Integer.toString(before.revision()),"name",Objects.toString(before.name(),"")),
                Map.of("code",code,"revision",Integer.toString(before.revision()+1),"name",name,
                        "permission",CompensationFoundation.CATALOG,"grant",proof.grant().toString()));
        return new Entry(component,currentDisplay(code));
    }

    private Display currentDisplay(String code) {
        return jdbc.query("""
                select display_name,revision,changed_at,reason from pay_component_display_versions
                where component_code=? order by revision desc limit 1
                """,(rs,n) -> display(rs),code).stream().findFirst().orElse(DEFAULT_DISPLAY);
    }

    private static Display display(ResultSet rs) throws SQLException {
        return new Display(rs.getString("display_name"),rs.getInt("revision"),
                rs.getTimestamp("changed_at").toInstant(),rs.getString("reason"));
    }

    private static PayComponentResponse response(PayComponent component) {
        return new PayComponentResponse(component.getCode(), component.getDirection(),
                component.getCalculationMethod(), component.getRateBased());
    }
}

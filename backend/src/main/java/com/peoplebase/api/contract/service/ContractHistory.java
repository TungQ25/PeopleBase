package com.peoplebase.api.contract.service;

import com.peoplebase.api.auth.service.AuthorizationService.Access;
import com.peoplebase.api.contract.dto.ContractPage.Actions;
import com.peoplebase.api.contract.dto.ContractEvents;
import com.peoplebase.api.contract.enums.ContractType;
import com.peoplebase.api.contract.entity.Contract;
import com.peoplebase.api.contract.enums.ContractStatus;
import com.peoplebase.api.common.exception.ConflictException;
import com.peoplebase.api.common.exception.BusinessRuleException;
import com.peoplebase.api.employee.service.EmployeeIdentityService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
class ContractHistory {
    static final String RETURN = "contract.return_to_draft";
    static final String CANCEL = "contract.cancel";
    private final JdbcTemplate sql;
    private final EmployeeIdentityService calendar;
    private final ObjectMapper json;

    private static final Set<String> DOCUMENT_EVENTS = Set.of("UPLOAD_FILE", "REPLACE_FILE");
    private static final Set<String> EVENTS = Set.of("CREATE", "RENEW", "UPDATE_DRAFT", "FINALIZE",
            "RETURN_TO_DRAFT", "ACTIVATE", "EXPIRE", "TERMINATE", "CANCEL", "UPLOAD_FILE", "REPLACE_FILE");

    // A history read is an observation of append-only evidence, not the command eligibility replay below.
    // Page only the Contract events; reason sidecars never consume a timeline slot or cursor.
    ContractEvents events(Contract contract, ContractEvents.Filters filters) {
        int size = filters.size() == null ? 20 : filters.size();
        var warnings = new ArrayList<String>();
        Boolean origin = sql.query("""
                select action in ('CREATE','RENEW') and before_data is null
                from audit_logs where entity_type='Contract' and entity_id=?
                    and action not in ('UPLOAD_FILE','REPLACE_FILE') order by id limit 1
                """, r -> r.next() && r.getBoolean(1), contract.getId());
        if (!Boolean.TRUE.equals(origin)) warnings.add("MISSING_ORIGIN");
        var items = sql.query("""
                with events as (
                    select a.*, lag(after_data) over chain prior,
                        lag(occurred_at) over chain prior_time,
                        row_number() over chain ordinal
                    from audit_logs a where entity_type='Contract' and entity_id=?
                    window chain as (partition by action in ('UPLOAD_FILE','REPLACE_FILE') order by id)
                )
                select e.*, r.sidecars from events e left join lateral (
                    select jsonb_agg(jsonb_build_object('actor',actor_id,'username',actor_username,
                        'action',action,'time',occurred_at,'reason',reason,'metadata',after_data)) sidecars
                    from audit_logs where entity_id=e.id and entity_type=case e.action
                        when 'RETURN_TO_DRAFT' then 'ContractReturnReason'
                        when 'ACTIVATE' then 'ContractActivationReason'
                        when 'EXPIRE' then 'ContractExpirationReason' end
                ) r on true where (?::bigint is null or e.id<?)
                order by e.id desc limit ?
                """, (r, n) -> {
            var flags = new ArrayList<String>();
            String action = r.getString("action"), reason = r.getString("reason");
            Long actor = r.getObject("actor_id", Long.class);
            String username = r.getString("actor_username");
            var time = r.getObject("occurred_at", LocalDateTime.class);
            var before = node(r.getString("before_data"));
            var after = node(r.getString("after_data"));
            boolean document = DOCUMENT_EVENTS.contains(action);
            if (actor == null || username == null || username.isBlank()) flags.add("ACTOR_UNAVAILABLE");
            if (!EVENTS.contains(action)) flags.add("UNKNOWN_EVENT");
            var priorTime = r.getObject("prior_time", LocalDateTime.class);
            if (priorTime != null && time.isBefore(priorTime)) flags.add("CLOCK_ORDER");
            if (!document && r.getLong("ordinal") > 1 && !sameSnapshot(before, node(r.getString("prior")))) {
                flags.add("SNAPSHOT_GAP");
            }
            if (action.equals("RETURN_TO_DRAFT") || action.equals("ACTIVATE") || action.equals("EXPIRE")) {
                var sidecars = node(r.getString("sidecars"));
                reason = null;
                if (sidecars == null || sidecars.isEmpty()) flags.add("MISSING_REASON");
                else if (sidecars.size() != 1 || !validReason(sidecars.get(0), actor, username, time, action, after)) {
                    flags.add("INVALID_REASON");
                } else reason = text(sidecars.get(0), "reason");
            } else if ((action.equals("CANCEL") || action.equals("TERMINATE"))
                    && (reason == null || reason.isBlank())) flags.add("MISSING_REASON");
            ContractEvents.Values oldValues = null, newValues = null;
            if (document) flags.add("DOCUMENT_DETAILS_WITHHELD");
            else if (EVENTS.contains(action)) {
                oldValues = values(before, contract, flags);
                newValues = values(after, contract, flags);
                if (newValues != null && !transition(action, oldValues, newValues)) flags.add("INVALID_TRANSITION");
                if (after == null || before == null && !Set.of("CREATE", "RENEW").contains(action)) {
                    flags.add("SNAPSHOT_UNAVAILABLE");
                }
            }
            // The stored username survives account rename/disable; do not join a live actor profile.
            return new ContractEvents.Event(r.getString("id"), EVENTS.contains(action) ? action : "UNKNOWN",
                    username, time.toInstant(ZoneOffset.UTC), oldValues, newValues,
                    document || !EVENTS.contains(action) ? null : reason, flags.stream().distinct().toList());
        }, contract.getId(), filters.before(), filters.before(), size + 1);
        boolean more = items.size() > size;
        var page = List.copyOf(items.subList(0, Math.min(size, items.size())));
        return new ContractEvents(page, more ? page.getLast().id() : null, warnings);
    }

    private JsonNode node(String value) { return value == null ? null : json.readTree(value); }
    private static String text(JsonNode value, String field) {
        return value != null && value.path(field).isString() ? value.path(field).asString() : null;
    }

    private static boolean validReason(JsonNode reason, Long actor, String username, LocalDateTime time,
                                       String action, JsonNode after) {
        if (actor == null || username == null || username.isBlank()
                || !reason.path("actor").isIntegralNumber() || reason.path("actor").asLong() != actor
                || !java.util.Objects.equals(text(reason,"username"), username)
                || !"RECORD_REASON".equals(text(reason,"action"))
                || text(reason,"reason") == null || text(reason,"reason").isBlank()) return false;
        try {
            if (!time.equals(LocalDateTime.parse(text(reason,"time")))) return false;
        } catch (RuntimeException invalidTime) { return false; }
        if (!action.equals("ACTIVATE")) return true;
        var metadata = reason.path("metadata");
        // This is the version recorded at activation, never the current (possibly newer) row version.
        return metadata.isObject() && metadata.size() == 2 && metadata.path("version").isIntegralNumber()
                && metadata.path("version").canConvertToLong() && metadata.path("version").asLong() > 0
                && text(metadata,"effectiveFrom") != null
                && text(metadata,"effectiveFrom").equals(text(after,"start_date"));
    }

    private static ContractEvents.Values values(JsonNode snapshot, Contract contract, List<String> flags) {
        if (snapshot == null) return null;
        if (!snapshot.isObject() || !snapshot.path("id").isIntegralNumber()
                || !snapshot.path("employee_id").isIntegralNumber()
                || !snapshot.path("id").canConvertToLong() || !snapshot.path("employee_id").canConvertToLong()
                || snapshot.path("id").asLong() != contract.getId()
                || snapshot.path("employee_id").asLong() != contract.getEmployee().getId()) {
            flags.add("SNAPSHOT_UNAVAILABLE"); return null;
        }
        try {
            String code = text(snapshot,"contract_code");
            if (code == null || code.isBlank()) throw new IllegalArgumentException();
            return new ContractEvents.Values(code, ContractType.valueOf(text(snapshot,"contract_type")),
                    ContractStatus.valueOf(text(snapshot,"status")), date(snapshot,"signed_date"),
                    LocalDate.parse(text(snapshot,"start_date")), date(snapshot,"end_date"), date(snapshot,"termination_date"));
        } catch (RuntimeException invalidSnapshot) {
            flags.add("SNAPSHOT_UNAVAILABLE"); return null;
        }
    }

    private static LocalDate date(JsonNode value, String field) {
        return value.path(field).isNull() ? null : LocalDate.parse(text(value,field));
    }

    private static boolean transition(String action, ContractEvents.Values before, ContractEvents.Values after) {
        var old = before == null ? null : before.status();
        var next = after.status();
        return switch (action) {
            case "CREATE", "RENEW" -> before == null && next == ContractStatus.DRAFT;
            case "UPDATE_DRAFT" -> old == ContractStatus.DRAFT && next == ContractStatus.DRAFT;
            case "FINALIZE" -> old == ContractStatus.DRAFT && Set.of(ContractStatus.PENDING_EFFECTIVE,
                    ContractStatus.ACTIVE, ContractStatus.EXPIRED).contains(next);
            case "RETURN_TO_DRAFT" -> old == ContractStatus.PENDING_EFFECTIVE && next == ContractStatus.DRAFT;
            case "ACTIVATE" -> old == ContractStatus.PENDING_EFFECTIVE && next == ContractStatus.ACTIVE;
            case "EXPIRE" -> old == ContractStatus.ACTIVE && next == ContractStatus.EXPIRED;
            case "TERMINATE" -> old == ContractStatus.ACTIVE && next == ContractStatus.TERMINATED;
            case "CANCEL" -> (old == ContractStatus.DRAFT || old == ContractStatus.PENDING_EFFECTIVE)
                    && next == ContractStatus.CANCELLED;
            default -> false;
        };
    }

    private static boolean sameSnapshot(JsonNode before, JsonNode prior) {
        if (before == null || prior == null || !before.isObject() || !prior.isObject()) return false;
        var a = (tools.jackson.databind.node.ObjectNode) before.deepCopy();
        var b = (tools.jackson.databind.node.ObjectNode) prior.deepCopy();
        try {
            for (String field : List.of("created_at", "finalized_at", "terminated_at", "cancelled_at")) {
                if (text(a,field) != null) a.put(field, OffsetDateTime.parse(text(a,field)).toInstant().toString());
                if (text(b,field) != null) b.put(field, OffsetDateTime.parse(text(b,field)).toInstant().toString());
            }
            return a.equals(b);
        } catch (RuntimeException invalidTimestamp) { return false; }
    }

    enum State { ORIGINAL, RETURNED, PENDING, ACTIVE, EXPIRED, TERMINATED, CANCELLED, INVALID }

    static boolean allowed(Access actor, String permission, boolean original) {
        return actor.hasOrganization("contract.view") && actor.hasOrganization(permission)
                && (ContractFinalizationPolicy.headOrOwner(actor)
                    || original && CANCEL.equals(permission) && actor.roles().contains("HR_SPECIALIST"));
    }

    Actions actions(Contract contract, State history, Access actor) {
        boolean pending = history == State.PENDING && actor.date().isBefore(contract.getStartDate());
        boolean original = history == State.ORIGINAL;
        boolean returned = history == State.RETURNED;
        boolean canReturn = pending && allowed(actor, RETURN, false);
        boolean canCancel = (pending || original || returned) && allowed(actor, CANCEL, original);
        if (!canReturn && !canCancel && !returned) return null;
        if (payrollUsed(contract.getId(), contract.getStartDate(), contract.getEndDate())) {
            canReturn = canCancel = false;
        }
        return new Actions(canReturn ? contract.getVersion() : null, canCancel ? contract.getVersion() : null, returned);
    }

    // Draft transitions require a leaf. Termination checks all successors separately.
    // Require a single uninterrupted sequence, including earlier cycles, up to the actual row.
    State inspect(long id) {
        return inspect(id, false);
    }

    boolean active(long id) {
        return inspect(id, true) == State.ACTIVE;
    }

    State lineage(long id) { return inspect(id,true); }

    private State inspect(long id, boolean allowSuccessors) {
        var events = sql.query("""
                with snapshots as (
                    -- TIMESTAMPTZ in V6 JSON uses the writer's session offset. Rehydrate only for
                    -- comparison so equal instants survive changes of connection or time zone.
                    select a.*, to_jsonb(jsonb_populate_record(null::contracts,after_data)) recorded,
                        case when before_data is not null then
                            to_jsonb(jsonb_populate_record(null::contracts,before_data)) end preceding_row
                    from audit_logs a where entity_type='Contract' and entity_id=?
                      and action not in ('UPLOAD_FILE','REPLACE_FILE')
                ), events as (
                    select s.*, lag(recorded) over (order by id) prior,
                           count(*) filter (where action='FINALIZE') over (order by id) finalized
                    from snapshots s
                )
                select action, occurred_at, after_data->>'status' target, (after_data->>'start_date')::date starts,
                    (after_data->>'end_date')::date ends, (after_data->>'termination_date')::date terminated,
                    case when action in ('RETURN_TO_DRAFT','EXPIRE') then (
                        select case when count(*)=1 and bool_and(r.actor_id=e.actor_id and r.actor_username=e.actor_username
                                   and r.action='RECORD_REASON' and r.occurred_at=e.occurred_at)
                               then max(r.reason) end
                        from audit_logs r where r.entity_type=case e.action when 'RETURN_TO_DRAFT'
                            then 'ContractReturnReason' else 'ContractExpirationReason' end and r.entity_id=e.id
                    ) else reason end reason,
                    actor_id is not null and after_data->>'id'=c.id::text
                      and after_data->>'employee_id'=c.employee_id::text
                      and (after_data->>'previous_contract_id') is not distinct from c.previous_contract_id::text
                      and (c.previous_contract_id is null or exists(select from contracts source
                          where source.id=c.previous_contract_id and source.employee_id=c.employee_id
                            and (after_data->>'start_date')::date > coalesce(source.termination_date,source.end_date)))
                      and (finalized=0 or after_data->>'contract_code'=c.contract_code)
                      and preceding_row is not distinct from prior
                      and case action
                        when 'CREATE' then c.previous_contract_id is null
                        when 'RENEW' then c.previous_contract_id is not null
                        when 'UPDATE_DRAFT' then true
                        when 'FINALIZE' then after_data->>'finalized_by_id'=actor_id::text
                            and after_data->>'finalized_at' is not null and after_data->>'signed_date' is not null
                        when 'ACTIVATE' then after_data->>'finalized_at' is not null
                            and after_data->>'finalized_by_id' is not null
                            and recorded - 'status' = preceding_row - 'status'
                        when 'EXPIRE' then after_data->>'end_date' is not null
                            and recorded - 'status' = preceding_row - 'status'
                            and after_data->>'termination_date' is null
                        when 'TERMINATE' then after_data->>'terminated_by_id'=actor_id::text
                            and after_data->>'terminated_at' is not null and after_data->>'termination_date' is not null
                            and after_data->>'termination_reason'=reason
                        when 'RETURN_TO_DRAFT' then after_data->>'finalized_at' is null
                            and after_data->>'finalized_by_id' is null
                        when 'CANCEL' then after_data->>'cancelled_by_id'=actor_id::text
                            and after_data->>'cancelled_at' is not null and after_data->>'cancellation_reason'=reason
                        else false end valid,
                    recorded - array['effective_period','version','updated_at','updated_by_id']
                        = to_jsonb(c)-array['effective_period','version','updated_at','updated_by_id'] current_row_matches
                from events e join contracts c on c.id=e.entity_id
                where ? or not exists(select from contracts child where child.previous_contract_id=c.id)
                order by e.id
                """, (r,n) -> new Event(r.getString("action"), r.getString("target"), r.getString("reason"),
                r.getObject("occurred_at", LocalDateTime.class), r.getObject("starts", LocalDate.class),
                r.getObject("ends",LocalDate.class),r.getObject("terminated",LocalDate.class),
                r.getBoolean("valid"), r.getBoolean("current_row_matches")), id, allowSuccessors);
        if (events.isEmpty() || !events.getLast().matches()) return State.INVALID;
        State state = null;
        LocalDateTime previous = null;
        for (var event : events) {
            if (!event.valid() || event.start() == null || previous != null && event.time().isBefore(previous)) {
                return State.INVALID;
            }
            var next = switch (event.action()) {
                case "CREATE", "RENEW" -> state == null && event.is("DRAFT") ? State.ORIGINAL : State.INVALID;
                case "UPDATE_DRAFT" -> draft(state) && event.is("DRAFT") ? state : State.INVALID;
                case "FINALIZE" -> {
                    if (!draft(state)) yield State.INVALID;
                    if (event.is("ACTIVE") && dateMatches(event, false)) yield State.ACTIVE;
                    if (event.is("EXPIRED") && expiredDate(event)) yield State.EXPIRED;
                    yield event.is("PENDING_EFFECTIVE") && beforeStart(event) ? State.PENDING : State.INVALID;
                }
                case "ACTIVATE" -> state == State.PENDING && event.is("ACTIVE") && dateMatches(event, false)
                        ? State.ACTIVE : State.INVALID;
                case "EXPIRE" -> state == State.ACTIVE && event.is("EXPIRED") && event.justified() && expiredDate(event)
                        ? State.EXPIRED : State.INVALID;
                case "TERMINATE" -> state == State.ACTIVE && event.is("TERMINATED") && event.justified()
                        && terminationDate(event) ? State.TERMINATED : State.INVALID;
                case "RETURN_TO_DRAFT" -> state == State.PENDING && event.is("DRAFT") && event.justified()
                        && beforeStart(event) ? State.RETURNED : State.INVALID;
                case "CANCEL" -> (draft(state) || state == State.PENDING && beforeStart(event))
                        && event.justified() && event.is("CANCELLED") ? State.CANCELLED : State.INVALID;
                default -> State.INVALID;
            };
            if (next == State.INVALID) return next;
            state = next;
            previous = event.time();
        }
        return state;
    }

    static boolean draft(State state) {
        return state == State.ORIGINAL || state == State.RETURNED;
    }

    private boolean beforeStart(Event event) {
        return dateMatches(event, true);
    }

    private boolean dateMatches(Event event, boolean before) {
        try {
            return calendar.businessDate(event.time().toInstant(ZoneOffset.UTC)).isBefore(event.start()) == before;
        } catch (BusinessRuleException missingHistoricalCalendar) {
            return false;
        }
    }

    private boolean expiredDate(Event event) {
        try {
            return event.end()!=null && calendar.businessDate(event.time().toInstant(ZoneOffset.UTC)).isAfter(event.end());
        } catch (BusinessRuleException missingCalendar) { return false; }
    }

    private boolean terminationDate(Event event) {
        try {
            return event.terminated()!=null && !event.terminated().isBefore(event.start())
                    && (event.end()==null || !event.terminated().isAfter(event.end()))
                    && calendar.businessDate(event.time().toInstant(ZoneOffset.UTC)).equals(event.terminated());
        } catch (BusinessRuleException missingCalendar) { return false; }
    }

    private record Event(String action, String target, String reason, LocalDateTime time, LocalDate start,
                         LocalDate end,LocalDate terminated,
                         boolean valid, boolean matches) {
        boolean is(String status) { return status.equals(target); }
        boolean justified() { return reason != null && !reason.isBlank(); }
    }

    // V6 leaves reason null on RETURN_TO_DRAFT and V3 is append-only. Store only the reason
    // under the generated audit ID, never a second Contract event or a second state snapshot.
    void attachReason(long id, long cursor, long actor, String reason) {
        int inserted = sql.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason)
                select 'ContractReturnReason',id,'RECORD_REASON',actor_id,actor_username,occurred_at,?
                from audit_logs where entity_type='Contract' and entity_id=? and action='RETURN_TO_DRAFT'
                    and id>? and actor_id=? and reason is null
                """, reason, id, cursor, actor);
        if (inserted != 1 || !Boolean.TRUE.equals(sql.queryForObject("""
                select count(*)=1 and bool_and(r.reason=?) from audit_logs a join audit_logs r
                    on r.entity_type='ContractReturnReason' and r.entity_id=a.id
                where a.entity_type='Contract' and a.entity_id=? and a.id>? and a.action='RETURN_TO_DRAFT'
                """, Boolean.class, reason, id, cursor))) {
            throw new ConflictException("Không lưu được lý do trả về bản nháp.");
        }
    }

    // This reason-only sidecar does not claim version lineage or Payroll equivalence.
    void attachExpirationReason(long id,long cursor,long actor,String reason) {
        int count=sql.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason)
                select 'ContractExpirationReason',id,'RECORD_REASON',actor_id,actor_username,occurred_at,?
                from audit_logs where entity_type='Contract' and entity_id=? and id>? and action='EXPIRE' and actor_id=?
                """,reason,id,cursor,actor);
        if (count!=1 || !Boolean.TRUE.equals(sql.queryForObject("""
                select count(*)=1 and bool_and(r.reason=? and r.action='RECORD_REASON'
                    and r.actor_id=a.actor_id and r.actor_username=a.actor_username and r.occurred_at=a.occurred_at)
                from audit_logs a join audit_logs r on r.entity_type='ContractExpirationReason' and r.entity_id=a.id
                where a.entity_type='Contract' and a.entity_id=? and a.id>? and a.action='EXPIRE'
                """,Boolean.class,reason,id,cursor))) throw new ConflictException("Không lưu được căn cứ hết hạn tự nhiên.");
    }

    long lastEvent(long id) {
        return sql.queryForObject("""
                select coalesce(max(id),0) from audit_logs where entity_type='Contract' and entity_id=?
                """, Long.class, id);
    }

    // V6 supplies the sole ACTIVATE event. Bind confirmation to its ID, never add another transition.
    void attachTransitionReason(Contract row, long cursor, long actor, String reason) {
        int count = sql.update("""
                insert into audit_logs(entity_type,entity_id,action,actor_id,actor_username,occurred_at,reason,after_data)
                select 'ContractActivationReason',a.id,'RECORD_REASON',a.actor_id,a.actor_username,a.occurred_at,?,
                    jsonb_build_object('version',c.version,'effectiveFrom',c.start_date)
                from audit_logs a join contracts c on c.id=a.entity_id
                where a.entity_type='Contract' and c.id=? and a.id>? and a.action='ACTIVATE' and a.actor_id=?
                """, reason,row.getId(),cursor,actor);
        if (count!=1 || !Boolean.TRUE.equals(sql.queryForObject("""
                select count(*)=1 and bool_and(r.reason=? and r.actor_id=a.actor_id
                    and r.actor_username=a.actor_username and r.occurred_at=a.occurred_at
                    and r.after_data=jsonb_build_object('version',c.version,'effectiveFrom',c.start_date))
                from audit_logs a join contracts c on c.id=a.entity_id join audit_logs r
                  on r.entity_type='ContractActivationReason' and r.entity_id=a.id and r.action='RECORD_REASON'
                where a.entity_type='Contract' and c.id=? and a.id>? and a.action='ACTIVATE'
                """,Boolean.class,reason,row.getId(),cursor))) {
            throw new ConflictException("Không lưu được xác nhận kích hoạt hợp đồng.");
        }
    }

    // Pin the event for this write, not the number of FINALIZE events over the entire lifetime.
    void verify(Contract row, long cursor, long actor, long version, ContractStatus before,
                String action, String reason) {
        if (row.getVersion() != version + 1 || !Boolean.TRUE.equals(sql.queryForObject("""
                select count(*)=1 and bool_and(a.actor_id=? and a.action=? and c.version=?
                    and a.before_data->>'status'=? and a.after_data->>'status'=?
                    and a.reason is not distinct from ?::text and a.occurred_at is not null
                    and a.after_data=to_jsonb(c)-array['effective_period','version','updated_at','updated_by_id']
                    and case a.action
                        when 'FINALIZE' then c.finalized_by_id=a.actor_id and c.finalized_at is not null
                            and c.effective_period=daterange(c.start_date,c.end_date,'[]')
                        when 'ACTIVATE' then c.updated_by_id=a.actor_id and c.finalized_at is not null
                            and c.finalized_at<=a.occurred_at at time zone 'UTC'
                            and a.before_data-'status'=a.after_data-'status'
                            and c.effective_period=daterange(c.start_date,c.end_date,'[]')
                            and exists(select from user_accounts u where u.id=a.actor_id and u.username=a.actor_username)
                        when 'EXPIRE' then c.updated_by_id=a.actor_id and c.finalized_at is not null
                            and c.finalized_at<=a.occurred_at at time zone 'UTC'
                            and a.before_data-'status'=a.after_data-'status'
                            and c.end_date is not null and c.termination_date is null
                            and c.effective_period=daterange(c.start_date,c.end_date,'[]')
                            and exists(select from user_accounts u where u.id=a.actor_id and u.username=a.actor_username)
                        when 'TERMINATE' then c.terminated_by_id=a.actor_id and c.terminated_at is not null
                            and c.termination_reason=a.reason and c.termination_date=?::date
                            and c.terminated_at=?::timestamptz and c.terminated_at>=c.finalized_at
                            and c.termination_asset_id is null
                            and exists(select from user_accounts u where u.id=a.actor_id and u.username=a.actor_username)
                            and c.effective_period=daterange(c.start_date,c.termination_date,'[]')
                            and to_jsonb(jsonb_populate_record(null::contracts,a.before_data))
                                = (select to_jsonb(jsonb_populate_record(null::contracts,prior.after_data))
                                   from audit_logs prior where prior.entity_type='Contract' and prior.entity_id=c.id
                                   and prior.id<a.id and prior.action in ('FINALIZE','ACTIVATE')
                                   order by prior.id desc limit 1)
                        when 'CANCEL' then c.cancelled_by_id=a.actor_id and c.cancelled_at is not null
                            and c.cancellation_reason=a.reason and c.effective_period is null
                        else c.finalized_at is null and c.finalized_by_id is null and c.effective_period is null end)
                from contracts c join audit_logs a on a.entity_type='Contract' and a.entity_id=c.id
                where c.id=? and a.id>?
                """, Boolean.class, actor, action, version + 1, before.name(), row.getStatus().name(),
                reason, row.getTerminationDate(), row.getTerminatedAt() == null ? null
                        : java.sql.Timestamp.from(row.getTerminatedAt()), row.getId(), cursor))) {
            throw new ConflictException("Không xác minh được lịch sử hợp đồng. Vui lòng tải lại.");
        }
    }

    boolean payrollUsed(long id, LocalDate start, LocalDate end) {
        // The day resolver uses period intersection even without a typed reference.
        return Boolean.TRUE.equals(sql.queryForObject("""
                select exists(select from payroll_periods p where p.period_span && daterange(?,?,'[]')
                    and (p.status<>'OPEN' or p.input_lock_history_unknown or p.first_input_locked_at is not null
                        or exists(select from payroll_source_snapshots s where s.period_id=p.id)))
                or exists(select from compensation_assignments where contract_id=?)
                or exists(select from payroll_source_references where contract_id=?)
                """, Boolean.class, start, end, id, id));
    }
}

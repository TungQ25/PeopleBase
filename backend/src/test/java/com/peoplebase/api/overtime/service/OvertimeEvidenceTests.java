package com.peoplebase.api.overtime.service;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static com.peoplebase.api.overtime.service.OvertimeEvidence.*;
import static org.assertj.core.api.Assertions.assertThat;

@Tag("unit")
class OvertimeEvidenceTests {
    private final Instant start = Instant.parse("2026-12-11T11:00:00Z");
    private final Instant end = start.plusSeconds(7200);

    private Event event(int second,boolean in) {
        return new Event(second,null,in?"CHECK_IN":"CHECK_OUT",start.plusSeconds(second),"UNSCHEDULED_ATTENDANCE");
    }

    @Test void keepsOnlyTheRelevantSessionAndPreservesPrecision() {
        var in = new Event(20,3L,"CHECK_IN",start.plusNanos(123000),"UNMATCHED");
        var out = event(7000,false);
        var c = calculate(start,end,List.of(event(-5000,true),event(-4000,false),in,out));
        assertThat(c).isEqualTo(new Calculation(in,out,in.at(),out.at(),null));
    }

    @Test void duplicateOrSeparateSessionsCannotBeJoined() {
        assertThat(calculate(start,end,List.of(event(0,true),event(3,true),event(4,false))).exception())
                .isEqualTo("AMBIGUOUS");
        assertThat(calculate(start,end,List.of(event(0,true),event(3,false),event(5,true),event(7,false))).start()).isNull();
        assertThat(calculate(start,end,List.of(event(0,true),event(3,false),event(7,false))).start()).isNull();
    }

    @Test void normalShiftBoundaryMissingAndAdjacentEvidenceNeverGrantTime() {
        var normal = new Event(3,null,"CHECK_OUT",start.plusSeconds(4),"MATCHED");
        assertThat(calculate(start,end,List.of(event(1,true),normal,event(7,false))).start()).isNull();
        assertThat(calculate(start,end,List.of(event(1,true))).start()).isNull();
        assertThat(calculate(start,end,List.of(event(-100,true),event(0,false))).start()).isNull();
    }

    @Test void simultaneousCheckoutAndCheckinAtApprovalStartAreAmbiguous() {
        var result = calculate(start, end, List.of(event(-60,true), event(0,false),
                event(0,true), event(7200,false)));
        assertThat(result).isEqualTo(new Calculation(null,null,null,null,"AMBIGUOUS"));
    }

    @Test void exactApprovalBoundariesNeedNoClippingButAdjacentEvidenceGrantsNothing() {
        var in = event(0,true);
        var out = event(7200,false);
        assertThat(calculate(start,end,List.of(in,out))).isEqualTo(new Calculation(in,out,start,end,null));
        assertThat(calculate(start,end,List.of(event(7200,true),event(7500,false))))
                .isEqualTo(new Calculation(null,null,null,null,"MISSING_OR_OUTSIDE"));
    }

    @Test void sharedPairOnlyCoversDisjointIntersections() {
        var events = List.of(event(-10,true),event(7300,false));
        var middle = start.plusSeconds(3600);
        var first = calculate(start,middle,events);
        var second = calculate(middle,end,events);
        assertThat(first.end()).isEqualTo(second.start()).isEqualTo(middle);
        assertThat(first.start()).isEqualTo(start);
        assertThat(second.end()).isEqualTo(end);
        assertThat(second.exception()).isEqualTo("PARTIAL_COVERAGE");
    }
}

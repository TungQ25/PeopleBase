package com.peoplebase.api.overtime.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

final class OvertimeEvidence {
    record Event(long log, Long revision, String type, Instant at, String status) {
        boolean in() { return type.equals("CHECK_IN"); }
        boolean usable() { return status.equals("UNMATCHED") || status.equals("UNSCHEDULED_ATTENDANCE"); }
    }
    record Calculation(Event in, Event out, Instant start, Instant end, String exception) {}

    // Keep normal shift punches as session boundaries. Never bridge two separate sessions.
    static Calculation calculate(Instant start, Instant end, List<Event> ordered) {
        var pairs = new ArrayList<Calculation>();
        Event pending = null;
        boolean duplicate = false;
        boolean ambiguous = false;
        boolean paired = false;
        Instant previous = null;
        for (var event : ordered) {
            if (event.at().equals(previous) && !event.at().isBefore(start) && !event.at().isAfter(end))
                ambiguous = true;
            previous = event.at();
            if (!event.usable()) {
                paired = false;
                if (pending != null && pending.at().isBefore(end) && event.at().isAfter(start)) ambiguous = true;
                pending = null;
                duplicate = false;
            } else if (event.in()) {
                paired = false;
                duplicate |= pending != null;
                pending = event;
            } else {
                if (pending == null) {
                    if (paired || event.at().isAfter(start) && event.at().isBefore(end)) ambiguous = true;
                    continue;
                }
                var from = pending.at().isAfter(start) ? pending.at() : start;
                var to = event.at().isBefore(end) ? event.at() : end;
                if (from.isBefore(to)) {
                    paired = true;
                    ambiguous |= duplicate;
                    pairs.add(new Calculation(pending,event,from,to,
                            from.equals(pending.at()) && to.equals(event.at()) ? null : "PARTIAL_COVERAGE"));
                }
                pending = null;
                duplicate = false;
            }
        }
        if (pairs.isEmpty()) return new Calculation(null,null,null,null,"MISSING_OR_OUTSIDE");
        if (ambiguous || pairs.size()!=1 || pending!=null && pending.at().isBefore(end))
            return new Calculation(null,null,null,null,"AMBIGUOUS");
        return pairs.getFirst();
    }
}

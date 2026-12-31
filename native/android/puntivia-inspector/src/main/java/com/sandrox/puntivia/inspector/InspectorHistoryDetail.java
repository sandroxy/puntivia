package com.sandrox.puntivia.inspector;

import android.content.*;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Details read the captured snapshot. Opaque native extras remain explicitly transient. */
final class InspectorHistoryDetail {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    InspectorHistoryDetail(PuntiviaInspectorActivity h,InspectorTools t,InspectorToolLayout l){host=h;tools=t;layout=l;text=new InspectorHistoryText(h);}
    private String s(int id){return layout.u.s(id);}
    void show(InspectorHistoryPage.Visit visit) {
        InspectorHistoryDatabase.Record r=visit==null ? null : visit.record;
        if(r==null){note(s(pv_history_not_recorded));return;}
        TextView title = r.isRequest() ? layout.text(text.status(r),23,layout.u.ink,true) : InspectorOptics.title(layout.u,text.status(r),30);title.setTag("puntivia.historyDetail");layout.page.addView(title);layout.gap(layout.page,6);layout.note(text.date(r.receivedAtMs,true));layout.gap(layout.page,14);
        if(r.isRequest())request(r,visit);else observation(r,visit);
        configuration(r);
        Map<String,String> raw=new TreeMap<>(r.fields);raw.put("outcome",r.outcome);raw.put("recordID",r.id);rawFields(s(pv_history_raw_snapshot),raw,null);
        Map<String,String> extras=host.history.extras(r.id);if(!extras.isEmpty())rawFields(s(pv_history_transient_extras),extras,s(pv_history_extras_hint));
    }
    private void links(InspectorHistoryPage.Visit visit) {
        LinearLayout slot=layout.u.column();
        layout.page.addView(slot);
        if(visit.evidence!=null) render(slot,visit,false);
        else load(slot,visit);
    }
    private void load(LinearLayout slot,InspectorHistoryPage.Visit visit) {
        slot.removeAllViews();
        slot.addView(layout.text(s(pv_history_loading),13,layout.u.sub,false));
        host.history.evidence(visit.record,visit.link,(evidence,error)->{
            if(slot.getParent()!=layout.page || !host.runtime.hasConsent())return;
            slot.removeAllViews();
            if(error!=null) {
                layout.row(slot,"historyEvidenceRetry",s(pv_history_refresh),
                        s(pv_history_storage_failed)+" · "+InspectorHistory.describe(error),R.drawable.pv_refresh,()->load(slot,visit));
                return;
            }
            visit.evidence=evidence;
            render(slot,visit,true);
        });
    }
    private void render(LinearLayout slot,InspectorHistoryPage.Visit visit,boolean animate) {
        InspectorRequestContext context=new InspectorRequestContext(tools,layout,text);
        if(!visit.record.isRequest()) { context.parents(slot,visit.record,visit.evidence); return; }
        InspectorRequestEvidence evidence=visit.evidence.get(0);
        context.request(slot,evidence,animate);
        if("watch".equals(visit.record.fields.get("profile"))) {
            layout.gap(slot,12);
            InspectorToolLayout.Row row=layout.row(layout.panel(slot),"trackReview",s(pv_track_review),"",R.drawable.pv_chevron,null);
            LinearLayout reports=layout.u.column();
            slot.addView(reports);
            layout.tap(row.view,"trackReview",()->review(row,evidence,reports));
        }
    }

    private void observation(InspectorHistoryDatabase.Record r, InspectorHistoryPage.Visit visit){
        boolean accepted=r.category().equals("accepted");
        Map<String,String> f=r.fields;
        if(!r.category().equals("accepted")){layout.row(layout.panel(),"historyReason",s(pv_history_reason),text.reason(r),0,null);layout.gap(layout.page,12);}
        if(!f.containsKey("snapshotVersion"))note(s(pv_history_legacy_hint));
        if(!accepted) times(r);
        if(r.category().equals("error")) links(visit);
        layout.section(pv_history_position);LinearLayout position=layout.panel();
        String address=f.get("address");if(address!=null&&!address.isEmpty())layout.row(position,"historyAddress",address,"",0,null);
        String point=f.containsKey("latitude")&&f.containsKey("longitude")?f.get("longitude")+","+f.get("latitude"):null;
        InspectorToolLayout.Row coordinate=layout.row(position,"historyPosition",point==null?s(pv_history_no_coordinate):point.replace(",", ", "),f.containsKey("coordinateSystem")?InspectorCoordinateText.systemName(f.get("coordinateSystem")):"",0,null);
        if(point!=null){
            layout.readingFace(position);
            coordinate.name.setTypeface(android.graphics.Typeface.MONOSPACE);
            coordinate.name.setTextSize(18);
            coordinate.name.setTextIsSelectable(true);
            ImageView copy=layout.u.icon(R.drawable.pv_copy,layout.u.accent);copy.setPadding(layout.u.dp(12),layout.u.dp(12),layout.u.dp(12),layout.u.dp(12));copy.setContentDescription(s(pv_history_copy));
            layout.tap(copy,"historyCopy",()->{host.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(s(pv_history_position),point));host.notification.show(layout.surface.navigation,InspectorNotification.Kind.SUCCESS,s(pv_copied));});coordinate.view.addView(copy,layout.u.square(48));
            layout.command(position,"historyShowMap",s(pv_show_on_map),"",R.drawable.pv_map,false,()->{
                try{host.showHistory(r);}catch(LocationProblem error){host.notification.show(layout.surface.navigation,InspectorNotification.Kind.ERROR,s(pv_history_map_unavailable)+" · "+host.fmt.problem(error));}
            });
        }
        if(!r.category().equals("error")) links(visit);
        layout.section(pv_history_observations);LinearLayout measures=layout.panel();fact(measures,pv_history_accuracy,text.accuracy(r)==null?s(pv_field_absent):text.accuracy(r));fact(measures,pv_source,text.source(f.get("source")));
        String permission=f.getOrDefault("permission","").toLowerCase(Locale.ROOT);fact(measures,pv_history_permission,s(permission.equals("precise")?pv_precise:permission.equals("approximate")||permission.equals("reduced")?pv_approx:permission.equals("denied")?pv_denied:pv_field_absent));
        String[] keys={"altitudeMeters","speedMetersPerSecond","courseDegrees","satellites"},units={" m"," m/s","°",""};int[] labels={pv_altitude,pv_speed,pv_course,pv_satellites};
        for(int i=0;i<keys.length;i++)if(f.containsKey(keys[i]))fact(measures,labels[i],text.number(r,keys[i],units[i],i<2?1:0));
        String building=f.getOrDefault("buildingName",f.get("buildingID"));if(building!=null)fact(measures,pv_capability_building,building);
        if(f.containsKey("indoorState")){String indoor=f.get("indoorState");fact(measures,pv_history_indoor_state,s(indoor.equals("awaiting_building")?pv_indoor_waiting:indoor.equals("requested")?pv_indoor_requested:indoor.equals("declined")?pv_indoor_declined:pv_off_label));}
        if(f.containsKey("provider.mockGnssProbability")){fact(measures,pv_location_mock_risk,f.get("provider.mockGnssProbability"));note(s(pv_location_risk_hint));}
        if(f.containsKey("floor"))fact(measures,pv_floor,f.get("floor"));
        if(f.containsKey("environment")&&!f.get("environment").equals("unknown"))fact(measures,pv_environment,s(f.get("environment").equals("indoor")?pv_indoor:f.get("environment").equals("outdoor")?pv_outdoor:pv_undetermined));
        if(accepted) times(r);
    }
    private void times(InspectorHistoryDatabase.Record r) {
        Map<String,String> f=r.fields;
        layout.section(pv_history_times);LinearLayout times=layout.panel();fact(times,pv_history_sampled,time(f.get("sampledAtMs")));
        if(f.containsKey("provider.networkTime")) fact(times,pv_history_network_time,f.get("provider.networkTime"));
        fact(times,pv_history_received,text.date(r.receivedAtMs,true));
        if(f.containsKey("sampledAtMs")){fact(times,pv_history_delta,String.format(Locale.getDefault(),"%.3f s",(r.receivedAtMs-Long.parseLong(f.get("sampledAtMs")))/1000.0));note(s(pv_history_delta_hint));}
    }
    private void request(InspectorHistoryDatabase.Record r,InspectorHistoryPage.Visit visit){
        if(text.interrupted(r))note(s(pv_history_interrupted_hint));
        links(visit);
        layout.section(pv_history_request_state);LinearLayout status=layout.panel();Map<String,String> f=r.fields;
        fact(status,pv_configuration_scope,s("single".equals(f.get("profile"))?pv_profile_once:pv_profile_watch));
        fact(status,pv_history_request_start,time(f.get("startedAtMs")));fact(status,pv_history_first_fix,"0".equals(f.get("deliveredCount"))?s(pv_history_no_accepted):time(f.get("firstAcceptedAtMs")));
        boolean ongoing=!f.containsKey("endedAtMs") && !text.interrupted(r)
                && ("waiting".equals(r.outcome) || "active".equals(r.outcome));
        fact(status,pv_history_request_end,ongoing ? s(pv_request_ongoing) : time(f.get("endedAtMs")));
        fact(status,pv_history_callbacks_count,f.getOrDefault("callbackCount",s(pv_history_not_recorded)));fact(status,pv_history_delivered_count,f.getOrDefault("deliveredCount",s(pv_history_not_recorded)));
        if(f.containsKey("errorCode"))note(host.fmt.eventName(f.get("errorCode"))+(f.containsKey("nativeCode")?" · "+f.get("nativeCode"):""));
        layout.section(pv_history_events);events(layout.page,new HashSet<>(Arrays.asList(f.getOrDefault("attemptKeys","").split("\n"))));
    }
    private void review(InspectorToolLayout.Row row, InspectorRequestEvidence evidence, LinearLayout reports) {
        reports.removeAllViews();
        if (!row.view.isClickable() || !host.runtime.hasConsent() || host.trackPlayer != null) return;
        row.view.setClickable(false);
        row.hint("");
        Runnable loading = () -> row.status(s(pv_history_loading));
        row.view.postDelayed(loading,180);
        host.history.track(evidence.request.id,evidence.link.filter.ceiling,(track,error) -> {
            row.view.removeCallbacks(loading);
            row.view.setClickable(true);
            row.status("");
            if (!row.view.isAttachedToWindow() || !host.runtime.hasConsent()) return;
            if (error != null) {
                row.hint.setTag("puntivia.trackReadError");
                row.hint(s(pv_history_storage_failed)+" · "+InspectorHistory.describe(error));
            } else if (track.playback == null) {
                row.hint.setTag("puntivia.trackUnavailable");
                row.hint(track.retained == 0 ? s(pv_track_empty) : s(pv_track_untimed));
                if (track.retained > 0) {
                    layout.gap(reports,8);
                    TextView open = layout.u.button(pv_track_inspect_reports,"trackReports",() -> {
                        if (!host.runtime.hasConsent()) return;
                        InspectorSheet sheet = new InspectorSheet(layout.u,s(pv_track_reports));
                        new InspectorReportSheet(host,track,sheet,null).timeline();
                        Subscription withdrawal = host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
                        sheet.onDismiss(withdrawal::close);
                        sheet.show();
                    });
                    reports.addView(open,new LinearLayout.LayoutParams(-1,-2));
                }
            } else if (row.view.hasWindowFocus() && host.trackPlayer == null && !host.isFinishing()) {
                InspectorTrackPlayer.open(host,track);
            }
        });
    }

    private String time(String value){return value==null?s(pv_history_not_recorded):text.date(Long.parseLong(value),true);}
    private void note(String message){TextView v=layout.text(message,12,layout.u.sub,false);v.setPadding(0,layout.u.dp(8),0,layout.u.dp(8));layout.page.addView(v);}
    private void fact(LinearLayout parent,int label,String value){layout.row(parent,"historyFact."+label,s(label),"",0,null).value(value);}
    private void configuration(InspectorHistoryDatabase.Record r){
        layout.section(pv_history_actual);note(s(pv_history_config_hint));
        if(r.fields.containsKey("configurationSystem")){fact(layout.panel(),pv_crs_label,InspectorCoordinateText.systemName(r.fields.get("configurationSystem")));layout.gap(layout.page,10);}
        SortedSet<String> keys=new TreeSet<>(r.actual.keySet());keys.addAll(r.arguments.keySet());
        if(keys.isEmpty()){layout.row(layout.panel(),"historyNoConfiguration",s(pv_history_not_recorded),"",0,null);return;}
        disclosure(s(pv_history_actual)+" ("+keys.size()+")",body->{
            InspectorParameterText names=new InspectorParameterText(host);
            for(String key:keys){
                BaiduLocationSettings.Option option=null;try{option=BaiduLocationSettings.Option.valueOf(key);}catch(IllegalArgumentException ignored){/* Keep unrecognized SDK keys verbatim. */}
                String actual=r.actual.get(key),submitted=r.arguments.get(key),label=option==null?key:names.label(option);
                String value=actual==null?s(pv_history_not_readback):option==null?actual:names.display(option,actual);
                String hint=submitted!=null&&!submitted.equals(actual)?s(pv_history_submitted_value)+" · "+(option==null?submitted:names.display(option,submitted)):"";
                layout.row(body,"historyConfiguration."+key,label,hint,0,null).value(value);
            }
        });
    }
    private void rawFields(String title,Map<String,String> values,String hint){
        layout.gap(layout.page,12);disclosure(title,body->{
            if(hint!=null){TextView note=layout.text(hint,12,layout.u.sub,false);note.setPadding(layout.u.dp(14),layout.u.dp(10),layout.u.dp(14),layout.u.dp(10));body.addView(note);}
            for(String key:new TreeSet<>(values.keySet())){
                LinearLayout row=layout.u.column();row.setPadding(layout.u.dp(14),layout.u.dp(10),layout.u.dp(14),layout.u.dp(10));
                TextView name=layout.text(key,12,layout.u.sub,false),value=layout.text(values.get(key),13,layout.u.ink,false);value.setTextIsSelectable(true);row.addView(name);layout.gap(row,5);row.addView(value);
                if(body.getChildCount()>0)layout.line(body,14);body.addView(row);
            }
        });
    }
    private void disclosure(String title,java.util.function.Consumer<LinearLayout> fill){
        LinearLayout group=layout.panel(),body=layout.u.column();boolean[] created={false};
        InspectorToolLayout.Row row=layout.row(group,"historyDisclosure."+title,title,"",R.drawable.pv_down,()->{});
        row.view.setOnClickListener(v->{boolean show=body.getVisibility()!=View.VISIBLE;if(show&&!created[0]){created[0]=true;fill.accept(body);}body.setVisibility(show?View.VISIBLE:View.GONE);row.icon.setImageResource(show?R.drawable.pv_up:R.drawable.pv_down);});body.setVisibility(View.GONE);group.addView(body);
    }
    void events(LinearLayout parent,Set<String> attempts){
        TextView hint=layout.text(s(pv_history_events_hint),12,layout.u.sub,false);parent.addView(hint);layout.gap(parent,12);
        LinearLayout content=layout.u.column();parent.addView(content);content.addView(layout.text(s(pv_history_loading),13,layout.u.sub,false));
        host.history.events(null,(rows,error)->{
            content.removeAllViews();if(error!=null){layout.row(content,"historyEventsError",s(pv_history_storage_failed),InspectorHistory.describe(error),0,null);return;}
            List<InspectorHistoryDatabase.Record> filtered=new ArrayList<>();for(InspectorHistoryDatabase.Record r:rows)if(attempts==null||attempts.contains(r.fields.get("attemptKey")))filtered.add(r);
            if(filtered.isEmpty()){layout.row(content,"historyNoEvents",s(pv_history_no_events),"",0,null);return;}renderEvents(content,filtered,0);
        });
    }
    private void renderEvents(LinearLayout content,List<InspectorHistoryDatabase.Record> records,int page){
        content.removeAllViews();LinearLayout group=layout.u.column();content.addView(group);
        int end = Math.min(records.size(), page * 50 + 50);
        for(int i=page*50;i<end;i++){
            InspectorHistoryDatabase.Record r=records.get(i);List<String> detail=new ArrayList<>();String attempt=r.fields.get("attempt"),elapsed=r.fields.get("elapsedMs");if(attempt!=null)detail.add("#"+attempt);if(elapsed!=null)detail.add("+"+elapsed+" ms");
            detail.add(r.outcome);if(r.fields.containsKey("diagnosticType"))detail.add(s(pv_history_diagnostic_type)+" "+r.fields.get("diagnosticType"));
            String message=host.history.diagnosticMessage(r.id);if(message!=null)detail.add(message+" · "+s(pv_history_memory_only));
            if(r.fields.containsKey("nativeCode"))detail.add(r.fields.get("nativeCode"));if(r.fields.containsKey("diagnosticMessage"))detail.add(r.fields.get("diagnosticMessage"));
            LinearLayout item = InspectorLogEntry.event(layout.u, i == page * 50, i == end - 1,
                    r.category().equals("error") || r.outcome.equals("failed"));
            group.addView(item);
            InspectorToolLayout.Row row = layout.row(item, "historyEvent." + r.id,
                    host.fmt.eventName(r.outcome), String.join(" · ", detail), 0, null);
            row.value(text.clock(r.receivedAtMs));
            row.value.setFontFeatureSettings("tnum");
        }
        if(records.size()>50){layout.gap(content,12);content.addView(new InspectorPagination(layout,page,(records.size()+49)/50,false,"historyEvents",n->renderEvents(content,records,n)));}
    }
}

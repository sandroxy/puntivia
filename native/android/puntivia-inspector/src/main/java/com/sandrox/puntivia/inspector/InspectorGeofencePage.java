package com.sandrox.puntivia.inspector;

import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.text.SimpleDateFormat;
import com.sandrox.puntivia.location.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorGeofencePage {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorGeofences state;
    private final Handler main=new Handler(Looper.getMainLooper());
    private boolean queued;
    private int revision,offset,archiveOffset,eventLimit=30;
    private String regionId;
    private final Map<String,InspectorFenceRegion> snapshots=new HashMap<>();
    private InspectorFenceRun record;
    private final List<InspectorFenceProjection.Record> visits=new ArrayList<>();
    private Home home;
    InspectorGeofencePage(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout){this.host=host;this.tools=tools;this.layout=layout;state=host.fences();}
    static boolean handles(InspectorTools.Page page){return page==InspectorTools.Page.FENCES||page==InspectorTools.Page.FENCE_DETAIL||page==InspectorTools.Page.FENCE_ARCHIVE||page==InspectorTools.Page.FENCE_RECORD;}
    private String s(int key){return host.ui.s(key);}
    void show(){
        home=null;
        state.changed=()->{if(!handles(tools.page)||queued)return;queued=true;main.postDelayed(()->{queued=false;refresh();},80);};
        int token=++revision;
        if(tools.page==InspectorTools.Page.FENCES){
            state.reload(()->{if(token==revision&&tools.page==InspectorTools.Page.FENCES){home=new Home();home.update();home.history();}});
        }else if(tools.page==InspectorTools.Page.FENCE_ARCHIVE){archive(token);}
        else if(tools.page==InspectorTools.Page.FENCE_RECORD&&record!=null){detail(token);}
        else records(token);
    }
    private void refresh(){
        if(!handles(tools.page))return;
        if(tools.page==InspectorTools.Page.FENCES){if(home!=null){home.update();home.history();}return;}
        int token=++revision;
        if(tools.page==InspectorTools.Page.FENCE_ARCHIVE)archive(token);
        else if(tools.page==InspectorTools.Page.FENCE_RECORD&&record!=null)detail(token);
        else records(token);
    }
    /** Selection and live events retain the page, toolbar and existing region controls. */
    private final class Home {
        final TextView toggle,count,hint,error;
        final InspectorToolLayout.Row status;
        final LinearLayout regions,sources,history;
        final Map<String,InspectorToolLayout.Row> regionRows=new LinkedHashMap<>(),sourceRows=new LinkedHashMap<>();
        final Map<String,ImageView> checks=new HashMap<>();
        final List<InspectorGeofences.Source> renderedSources=new ArrayList<>();
        boolean sourcesBuilt;
        String historyError;
        int historyRevision;
        Home(){
            toggle=layout.surface.toolbarActions.add(pv_fence_start,"fenceToggle",true,()->{if(state.running)state.stop();else state.start();update();});
            status=layout.taskStatus("fenceState", s(state.statusTitle()), s(pv_fence_lifetime));
            error=layout.text("",13,host.ui.bad,false);error.setPadding(0,host.ui.dp(19),0,0);layout.page.addView(error);
            count=layout.section(s(pv_fence_regions),"0");regions=layout.panel();
            hint=layout.text("",12,host.ui.muted,false);hint.setPadding(0,host.ui.dp(19),0,0);
            hint.setTag("puntivia.fenceSelectionHint");layout.page.addView(hint,new LinearLayout.LayoutParams(-1,-2));
            history=new LinearLayout(host);history.setOrientation(LinearLayout.VERTICAL);layout.page.addView(history);
            layout.gap(history,14);layout.row(layout.panel(history),"fenceArchive",s(pv_fence_archive),"",R.drawable.pv_chevron,()->{archiveOffset=0;tools.open(InspectorTools.Page.FENCE_ARCHIVE);});
            history.setVisibility(View.GONE);
            layout.gap(layout.page,14);layout.note(s(pv_fence_background_hint));
            layout.section(pv_fence_other_sources);sources=layout.panel();
        }
        void update(){
            toggle.setText(s(state.running?pv_fence_stop:pv_fence_start));toggle.setEnabled(state.running||!state.selected.isEmpty());
            status.name.setText(s(state.statusTitle()));status.value(host.getString(pv_fence_selected,state.selected.size()));
            String problem=state.error!=null?state.error:state.locationError!=null?state.locationError:historyError;
            error.setText(problem);error.setVisibility(problem==null?View.GONE:View.VISIBLE);
            List<InspectorFenceRegion> visible=new ArrayList<>(state.regions);
            for(InspectorFenceRegion region:state.active.values())if(region.source.equals("fence_other_sources")&&region.kind>=0)visible.add(region);
            List<String> ids=new ArrayList<>();for(InspectorFenceRegion region:visible)ids.add(region.id);
            if(!ids.equals(new ArrayList<>(regionRows.keySet()))||regions.getChildCount()==0){
                for(String id:regionRows.keySet())checks.remove(id);
                regions.removeAllViews();regionRows.clear();
                if(visible.isEmpty())layout.row(regions,"fenceEmpty",s(pv_fence_empty),s(pv_fence_empty_hint),0,null);
                for(InspectorFenceRegion region:visible){
                    InspectorToolLayout.Row row=layout.row(regions,"fenceRegion."+region.id,region.name,"",R.drawable.pv_chevron,()->{regionId=region.id;record=null;offset=0;tools.open(InspectorTools.Page.FENCE_DETAIL);});
                    regionRows.put(region.id,row);
                    if(!region.source.equals("fence_other_sources"))checks.put(region.id,selection(row,region.id,region.name));
                }
            }
            count.setText(Integer.toString(visible.size()));
            for(InspectorFenceRegion region:visible){
                InspectorToolLayout.Row row=regionRows.get(region.id);row.hint(regionHint(region));
                row.value(state.states.containsKey(region.id)?s(state.states.get(region.id)):"");row.view.setSelected(state.selected.contains(region.id));
            }
            hint.setText(s(state.running?pv_fence_selection_locked:pv_fence_select_hint));hint.setVisibility(state.regions.isEmpty()?View.GONE:View.VISIBLE);
            if(!sourcesBuilt||!renderedSources.equals(state.sources)){
                for(String id:sourceRows.keySet())checks.remove(id);
                sources.removeAllViews();sourceRows.clear();renderedSources.clear();renderedSources.addAll(state.sources);sourcesBuilt=true;
                for(InspectorGeofences.Source source:state.sources){
                    InspectorToolLayout.Row row=layout.row(sources,"fenceSource."+source.id,source.name,s(source.type),R.drawable.pv_down,()->{if(!state.running)sourceForm(source.type,source);});
                    layout.rowAction(row,R.drawable.pv_trash,pv_remove_object,"removeFenceSource."+source.id,true,()->{if(!state.running){state.selected.remove(source.id);state.sources.remove(source);update();history();}});
                    sourceRows.put(source.id,row);checks.put(source.id,selection(row,source.id,source.name));
                }
                layout.row(sources,"fenceOtherSources",s(pv_fence_source_create),"",R.drawable.pv_down,()->{if(!state.running)sourceMenu();});
            }
            for(InspectorGeofences.Source source:state.sources){
                InspectorToolLayout.Row row=sourceRows.get(source.id);
                row.value(s(state.states.getOrDefault(source.id,state.selected.contains(source.id)?pv_fence_source_added:pv_fence_stopped)));
                row.view.setEnabled(!state.running);row.icon.setVisibility(state.running?View.GONE:View.VISIBLE);
                row.view.findViewWithTag("puntivia.removeFenceSource."+source.id).setVisibility(state.running?View.GONE:View.VISIBLE);
            }
            sources.findViewWithTag("puntivia.fenceOtherSources").setEnabled(!state.running);
            for(Map.Entry<String,ImageView> item:checks.entrySet()){
                ImageView check=item.getValue();boolean selected=state.selected.contains(item.getKey());
                // Row selection propagates to children before their drawable is updated.
                check.setImageResource(selected?R.drawable.pv_region_checked:R.drawable.pv_region_unchecked);
                check.setSelected(selected);check.setEnabled(!state.running);check.setAlpha(state.running?.5f:1f);
            }
        }
        void history(){
            int token=++historyRevision;
            state.journal.page(null,null,0,(page,failure)->{
                if(home!=this||token!=historyRevision||tools.page!=InspectorTools.Page.FENCES)return;
                historyError=failure==null?null:failure.getMessage();
                if(failure==null)history.setVisibility(historicalRegions(page).isEmpty()?View.GONE:View.VISIBLE);
                update();
            });
        }
    }
    private String regionHint(InspectorFenceRegion region){
        String hint=s(sourceKey(region.source))+" · "+s(region.kind<0?pv_fence_other_sources:region.kind==3?pv_circle_shape:pv_polygon_shape)+(region.radiusMeters==null?"":" · "+number(region.radiusMeters)+" m");
        InspectorFenceProjection.Event event=state.latest.get(region.id);hint+="\n"+(event==null?s(pv_fence_no_events):clock(event.received)+" "+eventTitle(event));
        int burst=state.burst(region.id);if(burst>=4)hint+="\n"+host.getString(pv_fence_burst,burst);
        return hint;
    }
    private ImageView selection(InspectorToolLayout.Row row,String id,String name){
        View words=(View)row.name.getParent();
        if(!Boolean.TRUE.equals(row.view.getTag(R.id.pv_row_accessories))){
            words.setPadding(host.ui.dp(16),row.view.getPaddingTop(),0,row.view.getPaddingBottom());
        }else words.setPadding(host.ui.dp(16),words.getPaddingTop(),words.getPaddingRight(),words.getPaddingBottom());
        row.view.setPadding(0,0,row.view.getPaddingRight(),0);
        ImageView check=host.ui.icon(state.selected.contains(id)?R.drawable.pv_region_checked:R.drawable.pv_region_unchecked,host.ui.accent);
        check.setScaleType(ImageView.ScaleType.CENTER_INSIDE);check.setPadding(host.ui.dp(11),host.ui.dp(11),host.ui.dp(11),host.ui.dp(11));
        check.setMinimumHeight(host.ui.dp(44));check.setContentDescription(host.getString(pv_fence_select_region,name));
        check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        check.setSelected(state.selected.contains(id));
        check.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(host,info);info.setClassName(CheckBox.class.getName());info.setCheckable(true);info.setChecked(state.selected.contains(id));
            }
        });
        layout.tap(check,"fenceSelection."+id,()->{if(!state.running){if(!state.selected.add(id))state.selected.remove(id);if(home!=null)home.update();}});
        check.setEnabled(!state.running);check.setAlpha(state.running?.5f:1f);
        row.view.addView(check,0,new LinearLayout.LayoutParams(host.ui.dp(44),-1));
        return check;
    }
    private String number(double value){return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();}
    private int sourceKey(String source){return source.equals("fence_starred")?pv_fence_starred:source.equals("fence_other_sources")?pv_fence_other_sources:pv_fence_drawn;}
    private void loading(){
        if(layout.page.getChildCount()==0)layout.row(layout.panel(),"fenceLoading",s(pv_history_loading),"",0,null);
    }
    /** Keep the previous result visible until the next journal snapshot is ready. */
    private void replaceBody(int token,Runnable content){
        InspectorToolSurface.ReadingPosition position=layout.surface.position();
        InspectorTools.Page page=tools.page;
        layout.page.removeAllViews();content.run();
        layout.page.post(()->{if(token==revision&&tools.page==page)layout.surface.restore(position);});
    }
    private void records(int token){
        loading();
        state.journal.page(regionId,null,offset,(page,error)->{
            if(token!=revision||tools.page!=InspectorTools.Page.FENCE_DETAIL)return;
            replaceBody(token,()->{
                if(error!=null){layout.row(layout.panel(),"fenceRecordError",s(pv_fence_record_error),error.getMessage(),0,null);return;}
                snapshots.clear();snapshots.putAll(page.regions);
                InspectorFenceRegion current=state.active.get(regionId);
                for(InspectorFenceRegion region:state.regions)if(region.id.equals(regionId)){current=region;break;}
                if(current!=null)regionInfo(current,false);
                else for(InspectorFenceJournal.HistoryRegion area:page.archive)if(Objects.equals(area.id,regionId)&&area.snapshot!=null){regionInfo(area.snapshot,true);break;}
                layout.section(pv_fence_records);LinearLayout rows=layout.panel();
                if(page.rows.isEmpty())layout.row(rows,"fenceNoRecords",s(pv_fence_history_empty),"",0,null);
                for(InspectorFenceRun value:page.rows){
                    InspectorFenceRegion region=page.regions.get(value.session+":"+value.region);String name=region==null?s(value.region==null?pv_fence_unassociated:pv_fence_monitor):region.name;
                    layout.row(rows,"fenceRecord."+value.id,name,times(value),R.drawable.pv_chevron,()->{record=value;eventLimit=30;tools.open(InspectorTools.Page.FENCE_RECORD);});
                }
                layout.gap(layout.page,12);
                if(page.total>0)layout.page.addView(new InspectorPagination(layout,offset/30,Math.max(1,(page.total+29)/30),false,"fence",n->{offset=n*30;refresh();}));
                layout.gap(layout.page,10);layout.note(s(pv_fence_storage_hint));
            });
        });
    }
    private void detail(int token){
        loading();
        state.journal.page(record.region,record.id,0,(page,error)->{
            if(token!=revision||tools.page!=InspectorTools.Page.FENCE_RECORD)return;
            replaceBody(token,()->{
                if(error!=null){layout.note(error.getMessage());return;}
                snapshots.clear();snapshots.putAll(page.regions);visits.clear();visits.addAll(page.visits);if(page.selected==null){layout.note(s(pv_fence_record_expired));return;}record=page.selected;
                InspectorFenceRegion region=page.regions.get(record.session+":"+record.region);
                layout.row(layout.panel(),"fenceVisit",(region==null?s(record.region==null?pv_fence_unassociated:pv_fence_monitor):region.name),times(record),0,null);
                if(record.duration()!=null||visits.stream().anyMatch(v->v.duration()!=null||v.observationDuration()!=null)){layout.gap(layout.page,10);layout.note(s(pv_fence_time_basis));}
                if(region!=null)regionInfo(region,true);
                layout.section(pv_fence_events);LinearLayout events=layout.panel();
                int count = Math.min(eventLimit, page.details.size());
                for (int i = 0; i < count; i++) {
                    InspectorFenceProjection.Event event = page.details.get(i);
                    LinearLayout item = InspectorLogEntry.event(layout.u, i == 0, i == count - 1, event.problem != null);
                    events.addView(item);
                    layout.row(item, "fenceEvent." + event.id, clock(event.received) + " " + eventTitle(event),
                            eventHint(event), R.drawable.pv_down, () -> eventDetails(event));
                }
                if(eventLimit<page.details.size()){layout.gap(layout.page,12);layout.button(layout.page,pv_places_more,"fenceMoreEvents",0,()->{eventLimit+=30;refresh();},false);}
            });
        });
    }
    private void regionInfo(InspectorFenceRegion region,boolean historical){
        layout.section(historical?pv_fence_range_at_time:pv_fence_range);LinearLayout group=layout.panel();
        InspectorToolLayout.Row shape = layout.row(group, "fenceRangeName", region.name, "", 0, null);
        shape.value(s(region.kind == 3 ? pv_circle_shape : region.kind == 2 ? pv_polygon_shape : pv_fence_other_sources));
        if (region.kind == 2 || region.kind == 3) layout.objectKind(shape, region.kind);
        if(region.radiusMeters!=null)layout.row(group,"fenceRangeRadius",s(pv_circle_radius),"",0,null).value(number(region.radiusMeters));
        if(region.nativeGeometry!=null)layout.row(group,"fenceNativeGeometry",s(pv_fence_native_geometry),region.nativeGeometry,0,null);
        layout.row(group,"fenceRules",s(pv_fence_rules),s(pv_fence_rule),0,null);
        if(!region.points.isEmpty()){
            StringBuilder points=new StringBuilder();for(InspectorPlace p:region.points){if(points.length()>0)points.append('\n');points.append(InspectorCoordinateText.format(p.point));}
            layout.row(group,"fenceCoordinateSystem",s(pv_coordinate_source_system),"",0,null).value(InspectorCoordinateText.systemName(region.points.get(0).point.coordinateSystem));
            layout.row(group,"fenceCoordinates",s(pv_edit_coordinates),points.toString(),0,null);
        }
    }
    private void eventDetails(InspectorFenceProjection.Event event){
        InspectorSheet sheet=new InspectorSheet(host.ui,s(pv_fence_event_detail));
        layout.row(sheet.content,"fenceEventTime",eventTitle(event),clock(event.received),0,null);
        if(event.problem!=null)layout.row(sheet.content,"fenceEventError",s(pv_fence_error),event.problem,0,null);
        if(event.providerTime!=null)layout.row(sheet.content,"fenceProviderTime",s(pv_fence_provider_time),clock((long)(event.providerTime*1000)),0,null);
        if(!event.evidence.containsKey("coordinate"))layout.row(sheet.content,"fenceLocation",s(pv_fence_trigger_location),s(pv_fence_no_trigger),0,null);
        else if(!event.evidence.containsKey("coordinateSystem"))layout.row(sheet.content,"fenceLocationCrs",s(pv_fence_location_crs),s(pv_fence_unspecified_crs),0,null);
        for(Map.Entry<String,String> value:event.evidence.entrySet()){
            String key=value.getKey(),text=value.getValue();
            if(key.equals("accuracyMeters")||key.equals("nativeRadiusMeters"))text=String.format(Locale.getDefault(),"%.1f",Double.parseDouble(text));
            if(key.equals("coordinate")||key.equals("nativeGeometry")){
                StringBuilder formatted=new StringBuilder();for(String line:text.split("\n")){
                    String[] pair=line.split(",");if(formatted.length()>0)formatted.append('\n');
                    formatted.append(String.format(Locale.US,"%.8f,%.8f",Double.parseDouble(pair[0]),Double.parseDouble(pair[1])));
                }text=formatted.toString();
            }
            if(key.equals("coordinateSystem"))text=text.equals("gcj02")?"GCJ-02":text.equals("bd09ll")?"BD-09LL":text.equals("wgs84")?"WGS-84":text;
            if(key.equals("reason"))text=endReason(text);
            layout.row(sheet.content,"fenceEvidence."+key,s(evidenceTitle(key))+(key.endsWith("TriggerCount")?" · "+s(pv_fence_trigger_counts):""),text,0,null);
        }
        if(event.nativeStatus!=null)layout.row(sheet.content,"fenceNativeStatus",s(pv_fence_native_status),"",0,null).value(event.nativeStatus.toString());
        if(event.nativeId!=null)layout.row(sheet.content,"fenceNativeId",s(pv_fence_native_id),event.nativeId,0,null);
        layout.row(sheet.content,"fenceSession",s(pv_fence_session),event.session,0,null);sheet.show();
    }
    private String times(InspectorFenceRun run){
        List<String> lines=new ArrayList<>();
        if(run.started!=null)lines.add(host.getString(pv_fence_started_time,clock(run.started)));
        else if(run.requested!=null)lines.add(host.getString(pv_fence_requested_time,clock(run.requested)));
        else lines.add(s(pv_fence_start_not_retained));
        if(run.finished!=null){
            String end=host.getString(pv_fence_finished_time,clock(run.finished));
            if(run.duration()!=null)end+=" · "+host.getString(pv_fence_run_duration,duration(run.duration()));lines.add(end);
        }else if(run.status.equals("failed"))lines.add(host.getString(pv_fence_run_failure,clock(run.updated)));
        else if(run.status.equals("interrupted"))lines.add(host.getString("processEnded".equals(run.reason)?pv_fence_last_observation:pv_fence_run_interrupted,clock(run.updated),endReason(run.reason)));
        else lines.add(s(run.status.equals("running")?pv_fence_running:pv_fence_starting));
        return String.join("\n",lines);
    }
    private String eventHint(InspectorFenceProjection.Event event){
        List<String> lines=new ArrayList<>();if(event.problem!=null)lines.add(event.problem);
        for(InspectorFenceProjection.Record visit:visits)if(event.id.equals(visit.events.get(visit.events.size()-1))){
            if(visit.duration()!=null)lines.add(host.getString(pv_fence_duration,duration(visit.duration())));
            else if(visit.observationDuration()!=null)lines.add(host.getString(pv_fence_observation_duration,duration(visit.observationDuration())));
            if(visit.status.equals("stopped"))lines.add(s(pv_fence_no_departure_observed));
        }
        return String.join("\n",lines);
    }
    private List<InspectorFenceJournal.HistoryRegion> historicalRegions(InspectorFenceJournal.Page page){
        Set<String> current=new HashSet<>();for(InspectorFenceRegion region:state.regions)current.add(region.id);
        for(InspectorFenceRegion region:state.active.values())if(region.kind>=0)current.add(region.id);
        List<InspectorFenceJournal.HistoryRegion> result=new ArrayList<>();
        for(InspectorFenceJournal.HistoryRegion area:page.archive)if(!current.contains(area.id))result.add(area);
        return result;
    }
    private void archive(int token){
        loading();
        state.journal.page(null,null,0,(page,error)->{
            if(token!=revision||tools.page!=InspectorTools.Page.FENCE_ARCHIVE)return;
            replaceBody(token,()->{
                LinearLayout rows=layout.panel();
                if(error!=null){layout.row(rows,"fenceRecordError",s(pv_fence_record_error),error.getMessage(),0,null);return;}
                List<InspectorFenceJournal.HistoryRegion> areas=historicalRegions(page);
                if(areas.isEmpty())layout.row(rows,"fenceArchiveEmpty",s(pv_fence_archive_empty),"",0,null);
                for(int i=archiveOffset;i<Math.min(areas.size(),archiveOffset+30);i++){
                    InspectorFenceJournal.HistoryRegion area=areas.get(i);
                    layout.row(rows,"fenceArchivedRegion."+Objects.toString(area.id,"unassociated"),area.snapshot==null?s(area.id==null?pv_fence_unassociated:pv_fence_monitor):area.snapshot.name,
                        host.getString(pv_fence_archive_summary,clock(area.updated),area.count),R.drawable.pv_chevron,()->{regionId=area.id;record=null;offset=0;tools.open(InspectorTools.Page.FENCE_DETAIL);});
                }
                layout.gap(layout.page,12);
                if(!areas.isEmpty())layout.page.addView(new InspectorPagination(layout,archiveOffset/30,Math.max(1,(areas.size()+29)/30),false,"fenceArchive",n->{archiveOffset=n*30;refresh();}));
            });
        });
    }
    private String endReason(String reason){
        if(reason==null)return s(pv_fence_interrupted);
        switch(reason){case "manualStop":return s(pv_fence_manual_stop);case "hostClosed":return s(pv_fence_host_closed);
            case "consentWithdrawn":return s(pv_fence_consent_withdrawn);case "providerFailure":return s(pv_fence_error);
            case "processEnded":return s(pv_fence_process_ended);default:return s(pv_fence_interrupted);}
    }

    private String duration(long ms){if(ms<0)return s(pv_fence_duration_unknown);if(ms<1000)return s(pv_fence_less_second);long seconds=ms/1000;return seconds<60?host.getString(pv_fence_seconds,seconds):host.getString(pv_fence_minutes,seconds/60,seconds%60);}
    private String clock(long ms){return new SimpleDateFormat("MM-dd HH:mm:ss",Locale.getDefault()).format(new Date(ms));}
    private String eventTitle(InspectorFenceProjection.Event event){
        InspectorFenceRegion region=snapshots.get(event.session+":"+event.region);
        if(region==null)region=state.active.get(event.region);
        if(region==null)for(InspectorFenceRegion value:state.regions)if(value.id.equals(event.region)){region=value;break;}
        if(region!=null){
            int key=event.kind.equals("enter")?pv_fence_enter_region:event.kind.equals("exit")?pv_fence_exit_region:event.kind.equals("initialInside")?pv_fence_initial_inside_region:event.kind.equals("initialOutside")?pv_fence_initial_outside_region:event.kind.equals("stay")?pv_fence_stay_region:0;
            if(key!=0)return host.getString(key,region.name);
        }
        return s(event.kind.equals("initialInside")?pv_fence_first_inside:event.kind.equals("initialOutside")?pv_fence_initial_outside:event.kind.equals("interrupted")?pv_fence_interrupted:event.kind.equals("enter")?pv_fence_enter:event.kind.equals("exit")?pv_fence_exit:event.kind.equals("stay")?pv_fence_stay:event.kind.equals("registered")?pv_fence_start:event.kind.equals("failed")?pv_fence_error:(event.kind.equals("start")||event.kind.equals("requested"))?pv_fence_request_event:event.kind.equals("stop")?pv_fence_stop_event:pv_fence_unknown_event);
    }
    private int evidenceTitle(String key){
        switch(key){case "coordinate":return pv_edit_coordinates;case "coordinateSystem":return pv_fence_location_crs;case "accuracyMeters":return pv_fence_sample_accuracy;
            case "nativeGeometry":return pv_fence_native_geometry;case "nativeRadiusMeters":return pv_circle_radius;
            case "sampledAt":return pv_fence_sample_time;case "locationType":return pv_fence_location_type;case "nativeStayTime":return pv_fence_raw_stay;case "reason":return pv_fence_reason;
            case "enterTriggerCount":return pv_fence_enter;case "exitTriggerCount":return pv_fence_exit;case "stayTriggerCount":return pv_fence_stay;default:return pv_vendor_fields;}
    }

    private void sourceMenu(){
        InspectorSheet sheet=new InspectorSheet(host.ui,s(pv_fence_other_sources));
        for(int type:new int[]{pv_city_fence,pv_nearby_fence,pv_district_fence})layout.row(sheet.content,"fenceSourceType."+type,s(type),"",R.drawable.pv_down,()->{sheet.dialog.dismiss();sourceForm(type,null);});sheet.show();
    }
    private void sourceForm(int type,InspectorGeofences.Source existing){
        int[] labels=type==pv_district_fence?new int[]{pv_name_district}:type==pv_city_fence?new int[]{pv_keyword_input,pv_category_input,pv_city_input,pv_count_input}:new int[]{pv_keyword_input,pv_category_input,pv_edit_coordinates,pv_radius_metres,pv_count_input};
        String[] initial=new String[labels.length];Arrays.fill(initial,"");for(int i=0;i<labels.length;i++)if(labels[i]==pv_count_input)initial[i]="1";
        if(existing!=null){
            initial=type==pv_district_fence?new String[]{existing.city}:type==pv_city_fence?new String[]{existing.keyword,existing.category,existing.city,Integer.toString(existing.limit)}:new String[]{existing.keyword,existing.category,InspectorCoordinateText.format(existing.center),Float.toString(existing.radius),Integer.toString(existing.limit)};
        }
        layout.form(type,labels,initial,values->{
            for(int i=0;i<values.length;i++)if(labels[i]!=pv_category_input&&labels[i]!=pv_keyword_input&&values[i].trim().isEmpty())throw new IllegalArgumentException(host.getString(pv_input_enter,s(labels[i])));
            String keyword=type==pv_district_fence?"":values[0].trim(),category=type==pv_district_fence?"":values[1].trim(),city=type==pv_district_fence?values[0].trim():type==pv_city_fence?values[2].trim():"";
            if(type!=pv_district_fence&&keyword.isEmpty()&&category.isEmpty())throw new IllegalArgumentException(host.getString(pv_input_enter,s(pv_keyword_input)));
            GeoPoint center=type==pv_nearby_fence?InspectorCoordinateText.parse(values[2],host.runtime.coordinateSystem):null;
            float radius=type==pv_nearby_fence?Float.parseFloat(values[3]):0;int limit=type==pv_district_fence?1:Integer.parseInt(values[values.length-1]);
            if(limit<=0||(type==pv_nearby_fence&&(!Float.isFinite(radius)||radius<=0)))throw new IllegalArgumentException(s(pv_input_positive_number));
            InspectorGeofences.Source source=new InspectorGeofences.Source(existing==null?null:existing.id,type,type==pv_district_fence?city:keyword.isEmpty()?category:keyword,keyword,category,city,center,radius,limit);
            if(existing==null){state.sources.add(source);state.selected.add(source.id);}else state.sources.set(state.sources.indexOf(existing),source);refresh();
        });
    }
}

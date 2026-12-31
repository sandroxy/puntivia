package com.sandrox.puntivia.inspector;

import java.util.Collections;

/** One reader owns filters, page and a stable snapshot while collection continues independently. */
final class InspectorHistoryQuery {
    private final InspectorHistory source;
    java.util.Map<String,InspectorHistoryDatabase.Record> openRequests=Collections.emptyMap();

    InspectorRequestEvidence.Link link(InspectorHistoryDatabase.Record record) {
        return new InspectorRequestEvidence.Link(scope(),page.reading==null ? openRequests : page.reading.openRequests(),
                record.isRequest() ? null : record.id);
    }
    final String task, taskTitle, request;
    final boolean persistent, requests, home;
    boolean byRequest;
    ObservationDistribution.Focus selection;
    String category, sourceFilter, outcome, error, pageReadError;
    Long from, until, ceiling;
    InspectorHistoryFilter.Range range;
    int offset, newer;
    long revision;
    boolean loading=true, changed, visible, polling, snapshotExpired;
    InspectorHistoryDatabase.Page page=new InspectorHistoryDatabase.Page(Collections.emptyList(),Collections.emptyMap(),0);
    InspectorHistoryQuery(InspectorHistory source,String task,String title,String request,boolean requests){
        home=!requests && task==null && request==null;
        byRequest=home;
        this.source=source;this.task=task;taskTitle=title;this.request=request;this.requests=requests;persistent=source.persistent;
    }
    InspectorHistoryFilter scope(){return new InspectorHistoryFilter(category,sourceFilter,outcome,task,request,from,until,ceiling,requests,range,selection);}
    /** Detached reader position. Never retain the database, a subscription or the old activity. */
    static final class Position {
        private final InspectorHistoryFilter filter;
        private final InspectorHistoryDatabase.Page page;
        private final int offset;
        private final boolean byRequest;
        private final String error, pageReadError, title;
        private final java.util.Map<String,InspectorHistoryDatabase.Record> open;
        Position(InspectorHistoryQuery query) {
            title=query.taskTitle;
            open=query.openRequests;
            byRequest=query.byRequest;
            filter=query.scope();
            page=query.page;
            offset=query.offset;
            error=query.error;
            pageReadError=query.pageReadError;
        }
        InspectorHistoryQuery restore(InspectorHistory history) {
            InspectorHistoryQuery query=history.reader(filter.task,title,filter.request,filter.requests);
            query.openRequests=open;
            restore(query);
            if(filter.ceiling==null) history.read(query,filter,offset,false);
            return query;
        }
        void restore(InspectorHistoryQuery query) {
            // Discard the new reader's initial unfiltered load. Its next poll checks for newer records.
            query.revision++;
            query.polling=false;
            query.byRequest=byRequest;
            query.accept(filter,page,offset);
            query.error=error;
            query.pageReadError=pageReadError;
        }
    }
    int filteredCount(){return category==null?page.total():page.counts.getOrDefault(category,0);}
    int requestOffset(){return page.reading == null ? 0 : page.reading.offset;}
    int listOffset(){return byRequest ? requestOffset() : offset;}
    int pageCount(){
        int count = byRequest && page.reading != null ? page.reading.total : filteredCount();
        return Math.max(1,(count+49)/50);
    }
    void activity(String category, String sourceFilter, String outcome,
                  java.util.function.BiConsumer<InspectorHistoryActivity,Exception> done) {
        source.activity(category,sourceFilter,outcome,done);
    }
    void filter(String value){apply(new InspectorHistoryFilter(value,sourceFilter,outcome,task,request,from,until,null,requests,range));}
    void apply(InspectorHistoryFilter filter) {
        InspectorHistoryFilter next=filter.refreshed(System.currentTimeMillis());
        if(request!=null && ceiling!=null) {
            // Editing a child list must not advance the parent request's reading boundary.
            Long start=next.range!=null && next.range==range ? from : next.from;
            next=new InspectorHistoryFilter(next.category,next.source,next.outcome,task,request,
                    start,next.until,ceiling,false,next.range);
        }
        source.read(this,next,0,false);
    }
    void focus(String kind,String reason,ObservationDistribution.Focus focus) {
        if (!loading && ceiling!=null) source.read(this,new InspectorHistoryFilter(kind,sourceFilter,reason,task,request,from,until,ceiling,requests,range,focus),0,false);
    }
    void movePage(int step){jump(listOffset()/50+step);}
    void jump(int page){
        if(loading)return;
        int start=Math.max(0,Math.min(pageCount()-1,page))*50;
        source.read(this,scope(),byRequest ? offset : start,false,byRequest ? start : requestOffset());
    }
    void repairOffset(){source.read(this,scope(),Math.max(0,filteredCount()-1)/50*50,false,requestOffset());}
    void reload(){if(ceiling==null||page.total()==0)refresh();else source.read(this,scope(),offset,false,requestOffset());}
    void refresh(){source.read(this,scope().refreshed(System.currentTimeMillis()),0,false);}
    void poll(){if(visible&&!loading&&ceiling!=null)source.read(this,scope(),offset,true);}
    void clear(){if(task==null&&request==null)source.clear();}
    void accept(InspectorHistoryFilter filter,InspectorHistoryDatabase.Page value,int requestedOffset){
        selection=filter.focus;
        range=filter.range;
        category=filter.category;sourceFilter=filter.source;outcome=filter.outcome;from=filter.from;until=filter.until;
        ceiling=value.ceiling;page=value;offset=requestedOffset;newer=value.newer;changed=false;snapshotExpired=false;loading=false;
    }
}

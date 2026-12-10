package com.sandrox.puntivia.inspector;

import java.util.Collections;

/** One reader owns filters, page and a stable snapshot while collection continues independently. */
final class InspectorHistoryQuery {
    private final InspectorHistory source;
    final String task, taskTitle, request;
    final boolean persistent, requests;
    String category, sourceFilter, outcome, error;
    Long from, until, ceiling;
    int offset, newer;
    long revision;
    boolean loading=true, changed, visible, polling;
    InspectorHistoryDatabase.Page page=new InspectorHistoryDatabase.Page(Collections.emptyList(),Collections.emptyMap(),0);
    InspectorHistoryQuery(InspectorHistory source,String task,String title,String request,boolean requests){
        this.source=source;this.task=task;taskTitle=title;this.request=request;this.requests=requests;persistent=source.persistent;
    }
    InspectorHistoryFilter scope(){return new InspectorHistoryFilter(category,sourceFilter,outcome,task,request,from,until,ceiling,requests);}
    int filteredCount(){return category==null?page.total():page.counts.getOrDefault(category,0);}
    int pageCount(){return Math.max(1,(filteredCount()+49)/50);}
    void filter(String value){apply(new InspectorHistoryFilter(value,sourceFilter,outcome,task,request,from,until,null,requests));}
    void apply(InspectorHistoryFilter filter){source.read(this,filter,0,false);}
    void movePage(int step){jump(offset/50+step);}
    void jump(int page){if(!loading)source.read(this,scope(),Math.max(0,Math.min(pageCount()-1,page))*50,false);}
    void reload(){if(ceiling==null||page.total()==0)refresh();else source.read(this,scope(),offset,false);}
    void refresh(){InspectorHistoryFilter f=scope();source.read(this,new InspectorHistoryFilter(f.category,f.source,f.outcome,f.task,f.request,f.from,f.until,null,f.requests),0,false);}
    void poll(){if(visible&&!loading&&ceiling!=null)source.read(this,scope(),offset,true);}
    void clear(){if(task==null&&request==null)source.clear();}
    void accept(InspectorHistoryFilter filter,InspectorHistoryDatabase.Page value,int requestedOffset){
        category=filter.category;sourceFilter=filter.source;outcome=filter.outcome;from=filter.from;until=filter.until;
        ceiling=value.ceiling;page=value;offset=requestedOffset;newer=value.newer;changed=false;loading=false;
    }
}

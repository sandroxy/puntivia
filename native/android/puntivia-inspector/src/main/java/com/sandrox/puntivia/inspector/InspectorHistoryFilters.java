package com.sandrox.puntivia.inspector;

import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Filter edits remain local until the sheet's confirmation. */
final class InspectorHistoryFilters {
    final InspectorToolLayout layout;
    final InspectorHistoryQuery query;
    final int[] selection=new int[4];
    final String[] categories={null,"accepted","discarded","error"};
    final String[] sources={null,"gnss","wifi","cellular","network","offline","cache","unknown"};
    final String[] reasons={null,"coordinateRejected","networkCacheReplay","sampleTimeRepeated","sampleOutOfOrder"};
    InspectorHistoryFilters(InspectorToolLayout layout,InspectorHistoryQuery query){
        this.layout=layout;this.query=query;
        selection[1]=Math.max(0,Arrays.asList(categories).indexOf(query.category));selection[2]=Math.max(0,Arrays.asList(sources).indexOf(query.sourceFilter));selection[3]=Math.max(0,Arrays.asList(reasons).indexOf(query.outcome));
        if(query.from!=null){long age=System.currentTimeMillis()-query.from;selection[0]=query.from==today()?3:age<=3_660_000?1:age<=86_460_000?2:4;}
    }
    void show(){
        InspectorSheet sheet=new InspectorSheet(layout.u,layout.u.s(pv_history_filters));List<InspectorChoiceField> fields=new ArrayList<>();
        fields.add(choice(sheet,pv_history_range,new int[]{pv_history_range_all,pv_history_range_hour,pv_history_range_day,pv_history_range_today,pv_history_range_week},0));
        if(!query.requests){
            layout.line(sheet.content,0);
            fields.add(choice(sheet,pv_history_filter,new int[]{pv_history_all,pv_history_accepted,pv_history_discarded,pv_history_error},1));
            layout.line(sheet.content,0);
            fields.add(choice(sheet,pv_history_source_filter,new int[]{pv_history_any,pv_gnss,pv_wifi,pv_cellular,pv_network,pv_offline,pv_cache,pv_unknown},2));
            layout.line(sheet.content,0);
            fields.add(choice(sheet,pv_history_reason_filter,new int[]{pv_history_any,pv_history_invalid_coordinate,pv_history_cached,pv_history_duplicate,pv_history_out_of_order},3));
        }
        layout.gap(sheet.content,16);layout.command(sheet.content,"historyResetFilter",layout.u.s(pv_history_reset_filter),"",R.drawable.pv_undo,false,()->{Arrays.fill(selection,0);for(InspectorChoiceField f:fields)f.select(0);});
        sheet.confirmAction(()->{long now=System.currentTimeMillis();int range=selection[0];Long from=range==0?null:range==3?today():now-(range==1?3_600_000L:range==2?86_400_000L:604_800_000L);
            query.apply(new InspectorHistoryFilter(query.requests?null:categories[selection[1]],query.requests?null:sources[selection[2]],query.requests?null:reasons[selection[3]],query.task,query.request,from,null,null,query.requests));sheet.dialog.dismiss();});sheet.show();
    }
    InspectorChoiceField choice(InspectorSheet sheet,int title,int[] keys,int index){
        String[] names=new String[keys.length],ids=new String[keys.length];for(int i=0;i<keys.length;i++){names[i]=layout.u.s(keys[i]);ids[i]=index==1?"historyFilter."+(i==0?"all":categories[i]):"historyChoice."+index+"."+i;}
        return new InspectorChoiceField(layout,sheet.content,layout.u.s(title),index==1?"historyCategory":"historyFilter."+index,names,ids,selection[index],"",null,i->selection[index]=i);
    }
    static long today(){Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
}

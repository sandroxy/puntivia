package com.sandrox.puntivia.inspector;

import android.app.DatePickerDialog;
import android.text.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A paged directory of recordings and saved history. The foreground writer keeps its own subscriptions and capture. */
final class InspectorRecordingLibrary {
    static final class Reading {
        String search="";
        InspectorSavedHistory.Section section=InspectorSavedHistory.Section.ALL;
        long from,until=Long.MAX_VALUE;
        int page;
        InspectorToolSurface.ReadingPosition scroll;
    }

    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorRecording recording;
    private final InspectorHistoryText text;
    private final LinearLayout header,footer,sections;
    private final TextView dates,range,note,storage;
    private final InspectorInputField search;
    private final Adapter adapter=new Adapter();
    private final ListView list;
    private final SimpleDateFormat time=new SimpleDateFormat("HH:mm:ss",Locale.ROOT);
    private final SimpleDateFormat crossing=new SimpleDateFormat("MM/dd HH:mm:ss",Locale.ROOT);
    private final Map<String,InspectorRecordingPreview> previews=new HashMap<>();
    private final Map<String,String> failures=new HashMap<>();
    private final Set<String> requested=new HashSet<>();
    private final Reading reading=new Reading();
    private final Runnable refresh = () -> load(reading.page,false);
    private final Runnable searchChanged=() -> load(0,true);
    private Page page;
    private int generation;
    private boolean closed;
    private String opening, excluded;
    private boolean loading;

    InspectorRecordingLibrary(PuntiviaInspectorActivity host, InspectorToolLayout layout) {
        this.host=host;
        this.layout=layout;
        ui=layout.u;
        recording=host.recording;
        text=new InspectorHistoryText(host);
        storage=layout.surface.toolbarActions.add(pv_library_storage,"libraryStorage",false,R.drawable.pv_notice_info,this::storage);
        storage.setEnabled(false);
        header=ui.column();
        footer=ui.column();
        LinearLayout fields=ui.row();
        fields.setGravity(Gravity.CENTER_VERTICAL);
        InspectorRecordingReturn active = new InspectorRecordingReturn(ui,recording,InspectorRecordingReturn.Place.LIBRARY,null);
        InspectorToolLayout.tap(ui,active,"libraryRecording",() -> {
            if (!closed && opening==null && recording.hasTask()) {
                resign();
                InspectorRecordingScreen.open(host,null,true);
            }
        });
        header.addView(active,layout.lp(-1,60));
        header.addView(fields);
        search=new InspectorInputField(ui,ui.s(pv_library_search),ui.s(pv_library_search)).search();
        search.edit.setTag("puntivia.librarySearch");
        layout.flexible(fields,search);
        dates=button(pv_library_dates,"libraryDates",this::chooseDates);
        android.graphics.drawable.Drawable calendar=ui.context.getDrawable(R.drawable.pv_calendar).mutate();
        calendar.setBounds(0,0,ui.dp(16),ui.dp(16));
        dates.setCompoundDrawablePadding(ui.dp(6));
        dates.setCompoundDrawables(calendar,null,null,null);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-2,-2);
        size.leftMargin=ui.dp(10);
        fields.addView(dates,size);
        range=layout.text("",13,ui.ink,true);
        range.setTag("puntivia.libraryRange");
        range.setPadding(0,ui.dp(10),0,0);
        header.addView(range);
        sections=ui.row();
        sections.setGravity(Gravity.BOTTOM);
        layout.gap(header,10);
        header.addView(sections);
        note=layout.text("",13,ui.sub,false);
        note.setPadding(0,ui.dp(12),0,0);
        header.addView(note);
        layout.gap(header,18);
        list=layout.surface.showList(header,adapter,footer);
        list.setTag("puntivia.libraryList");
        list.setItemsCanFocus(true);
        list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        search.edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(Editable value) {
                if (closed || reading.search.contentEquals(value)) return;
                reading.search=value.toString();
                loading=true;
                generation++;
                list.removeCallbacks(searchChanged);
                list.postDelayed(searchChanged,180);
            }
        });
    }

    private TextView button(int key,String id,Runnable action) {
        TextView view=ui.button(key,id,action);
        view.setTextSize(14);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(ui.dp(48));
        view.setPadding(ui.dp(12),0,ui.dp(12),0);
        InspectorActionButton.style(view,ui,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
        return view;
    }

    void show(Reading previous) {
        recording.libraryReaders.add(refresh);
        if (previous!=null) {
            reading.section=previous.section;
            reading.search=previous.search;
            reading.from=previous.from;
            reading.until=previous.until;
            reading.scroll=previous.scroll;
            reading.page=previous.page;
            search.edit.setText(previous.search);
        }
        tabs();
        load(reading.page,false);
    }

    private void tabs() {
        sections.removeAllViews();
        for(InspectorSavedHistory.Section choice:InspectorSavedHistory.Section.values()) {
            boolean selected=choice==reading.section;
            LinearLayout part=ui.column();
            TextView label=layout.text(ui.s(choice.title),14,selected ? ui.accent : ui.sub,selected);
            label.setMinHeight(ui.dp(44));
            label.setGravity(Gravity.CENTER);
            part.addView(label,layout.lp(-1,-2));
            View line=new View(ui.context);
            line.setBackgroundColor(selected ? ui.accent : ui.outline);
            part.addView(line,layout.lp(-1,selected ? 2 : 1));
            layout.tap(part,"archiveSection."+choice.code,()->{
                if(choice==reading.section) return;
                resign();
                reading.section=choice;
                tabs();
                load(0,true);
            });
            part.setSelected(selected);
            LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(0,-2,1);
            if(choice!=InspectorSavedHistory.Section.ALL) box.leftMargin=ui.dp(6);
            sections.addView(part,box);
        }
    }

    void close() {
        closed=true;
        recording.libraryReaders.remove(refresh);
        list.removeCallbacks(searchChanged);
        generation++;
    }

    Reading position() {
        reading.scroll=layout.surface.position();
        return reading;
    }

    void update() {
        if (!Objects.equals(excluded,recording.protectedID())) load(reading.page,false);
    }

    private void load(int index,boolean reset) {
        if (closed || !host.runtime.hasConsent()) return;
        list.removeCallbacks(searchChanged);
        int token=++generation;
        String protectedID=recording.protectedID();
        excluded=protectedID;
        loading=true;
        String term=reading.search;
        long from=reading.from,until=reading.until;
        opening=null;
        if (reset) reading.scroll=null;
        boolean selected=until!=Long.MAX_VALUE;
        InspectorActionButton.style(dates,ui,selected,false,10,InspectorActionButton.Elevation.NAVIGATION);
        dates.getCompoundDrawables()[0].setTintList(dates.getTextColors());
        range.setVisibility(selected ? View.VISIBLE : View.GONE);
        if (selected) {
            String first=text.date(from,false),last=text.date(until-1,false);
            range.setText(first.equals(last) ? first : first+" – "+last);
        }
        updateNote();
        InspectorSavedHistory.Section section=reading.section;
        InspectorFormat format=new InspectorFormat(ui.context);
        recording.access(db -> db.page(protectedID,term,from,until,index,section,format),(result,error) -> {
            if (closed || token!=generation || !host.runtime.hasConsent()) return;
            if (error!=null) { showFailure(error); return; }
            loading=false;
            page=result;
            storage.setEnabled(true);
            reading.page=page.index;
            updateNote();
            previews.clear();
            requested.clear();
            failures.clear();
            footer.removeAllViews();
            adapter.notifyDataSetChanged();
            if (result.items.isEmpty()) empty(selected || section!=InspectorSavedHistory.Section.ALL || !term.trim().isEmpty());
            else if (page.pages>1) {
                layout.gap(footer,14);
                footer.addView(new InspectorPagination(ui,page.index,page.pages,false,"library",i -> load(i,true)));
            }
            if (reading.scroll!=null) {
                layout.surface.restore(reading.scroll);
                reading.scroll=null;
            } else if (reset || page.index!=index) list.setSelection(0);
        });
    }

    private void updateNote() {
        boolean limited=page!=null && page.savedBytes>=InspectorSavedStore.CAPACITY*9/10;
        boolean warning=limited || page!=null && page.used>=page.capacity*9/10;
        note.setVisibility(warning || !recording.persistent ? View.VISIBLE : View.GONE);
        note.setTextColor(warning ? ui.bad : ui.sub);
        note.setText(limited ? pv_archive_near_capacity : warning ? pv_library_storage_full : pv_recording_held);
    }

    private void empty(boolean filtered) {
        layout.gap(footer,42);
        TextView title=layout.text(ui.s(filtered ? pv_library_no_match : pv_library_empty),17,ui.ink,true);
        title.setGravity(Gravity.CENTER);
        footer.addView(title);
        layout.gap(footer,12);
        if (filtered) {
            TextView clear=button(pv_library_clear,"libraryClear",() -> {
                reading.from=0;
                reading.until=Long.MAX_VALUE;
                reading.section=InspectorSavedHistory.Section.ALL;
                tabs();
                search.edit.setText("");
                load(0,true);
            });
            LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(-2,-2);
            bounds.gravity=Gravity.CENTER_HORIZONTAL;
            footer.addView(clear,bounds);
        } else {
            TextView hint=layout.text(ui.s(pv_library_empty_note),14,ui.sub,false);
            hint.setGravity(Gravity.CENTER);
            footer.addView(hint);
        }
    }

    private void showFailure(Exception error) {
        page=null;
        loading=false;
        storage.setEnabled(false);
        adapter.notifyDataSetChanged();
        footer.removeAllViews();
        footer.addView(layout.text(ui.s(pv_recording_load_failed)+"\n"+error.getLocalizedMessage(),14,ui.bad,false));
        layout.gap(footer,12);
        footer.addView(button(pv_retry,"libraryRetry",() -> load(reading.page,false)));
        list.setSelection(0);
    }

    private void resign() {
        search.edit.clearFocus();
        InputMethodManager keyboard=ui.context.getSystemService(InputMethodManager.class);
        keyboard.hideSoftInputFromWindow(list.getWindowToken(),0);
    }

    private void open(Item item) {
        if (closed || loading || opening!=null || item.id.equals(recording.protectedID()) || !host.runtime.hasConsent()) return;
        resign();
        opening=item.id;
        int token=generation;
        openArchive(host,item,()->!closed && token==generation && host.tools.library==this,
                list,error->{ opening=null; if(error!=null) showFailure(error); });
    }

    /** The home shortcut uses the directory route without changing its search or inserting a back step. */
    static void openArchive(PuntiviaInspectorActivity host,Item item,java.util.function.BooleanSupplier valid,
                            View origin,java.util.function.Consumer<Exception> finish) {
        InspectorRecording recording=host.recording;
        InspectorTools tools=host.tools;
        InspectorTools.Page page=tools.page;
        if(item.saved!=null) {
            recording.access(db -> db.snapshots.read(item),(data,error)->{
                if(!valid.getAsBoolean() || !host.runtime.hasConsent()) return;
                finish.accept(error);
                if(error==null && host.tools==tools && tools.page==page && origin.hasWindowFocus() && origin.isShown())
                    tools.openSavedHistory(data);
            });
            return;
        }
        recording.access(db -> db.read(item.id),(data,error) -> {
            if(!valid.getAsBoolean() || !host.runtime.hasConsent()) return;
            finish.accept(error);
            if(error==null && host.tools==tools && tools.page==page && origin.hasWindowFocus()
                    && origin.isShown() && !item.id.equals(recording.protectedID()))
                InspectorRecordingScreen.open(host,null,false,recording.snapshot(item,data));
        });
    }

    private void storage() {
        if (page==null) return;
        resign();
        InspectorSheet sheet=new InspectorSheet(ui,ui.s(pv_library_storage));
        LinearLayout column=sheet.content;
        layout.gap(column,12);
        storageMeter(column,pv_library_storage_hint,page.used,page.capacity);
        storageMeter(column,pv_archive_limits,page.savedBytes,InspectorSavedStore.CAPACITY);
        column.addView(layout.text(ui.s(recording.persistent ? pv_library_storage_note : pv_library_storage_memory),14,ui.ink,false));
        layout.gap(column,14);
        column.addView(layout.text(ui.s(pv_library_limits),14,ui.sub,false));
        sheet.show();
    }

    private void storageMeter(LinearLayout column,int title,long bytes,long limit) {
        column.addView(layout.text(ui.s(title),13,ui.sub,true));
        layout.gap(column,12);
        String used=String.format(Locale.getDefault(),"%.2f / %d MiB",bytes/1048576.0,limit/1048576);
        TextView value=layout.text(used,23,ui.ink,false);
        value.setTypeface(ui.numericSerif);
        column.addView(value);
        layout.gap(column,12);
        ProgressBar meter=new ProgressBar(ui.context,null,android.R.attr.progressBarStyleHorizontal);
        meter.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.accent));
        meter.setMax(1000);
        meter.setProgress((int)(bytes*1000/limit));
        column.addView(meter,new LinearLayout.LayoutParams(-1,ui.dp(8)));
        layout.gap(column,14);
    }

    private void chooseDates() {
        resign();
        InspectorSheet sheet=new InspectorSheet(ui,ui.s(pv_library_dates));
        Calendar first=Calendar.getInstance(),last=Calendar.getInstance();
        if (reading.until!=Long.MAX_VALUE) {
            first.setTimeInMillis(reading.from);
            last.setTimeInMillis(reading.until-1);
        }
        LinearLayout column=sheet.content;
        layout.gap(column,12);
        column.addView(layout.text(ui.s(pv_library_dates_note),13,ui.sub,false));
        TextView[] values=new TextView[2];
        Runnable display=() -> {
            values[0].setText(text.date(first.getTimeInMillis(),false));
            values[1].setText(text.date(last.getTimeInMillis(),false));
        };
        for (int i=0;i<2;i++) {
            boolean start=i==0;
            Calendar chosen=start ? first : last;
            int key=start ? pv_library_start_date : pv_library_end_date;
            LinearLayout row=ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            layout.flexible(row,layout.text(ui.s(key),15,ui.ink,false));
            values[i]=button(key,start ? "libraryFrom" : "libraryUntil",() -> {
                DatePickerDialog picker=new DatePickerDialog(ui.context,(v,year,month,day) -> {
                    chosen.clear();
                    chosen.set(year,month,day);
                    if(first.after(last)) last.setTimeInMillis(first.getTimeInMillis());
                    display.run();
                },chosen.get(Calendar.YEAR),chosen.get(Calendar.MONTH),chosen.get(Calendar.DAY_OF_MONTH));
                if (!start) picker.getDatePicker().setMinDate(midnight(first));
                picker.show();
            });
            row.addView(values[i]);
            layout.gap(column,12);
            column.addView(row);
        }
        display.run();
        layout.gap(column,14);
        column.addView(button(pv_library_reset,"libraryResetDates",() -> {
            reading.from=0;
            reading.until=Long.MAX_VALUE;
            sheet.dialog.dismiss();
            load(0,true);
        }));
        sheet.confirmAction(() -> {
            reading.from=midnight(first);
            last.add(Calendar.DAY_OF_MONTH,1);
            reading.until=midnight(last);
            sheet.dialog.dismiss();
            load(0,true);
        });
        sheet.show();
    }

    private static long midnight(Calendar date) {
        Calendar day=Calendar.getInstance(date.getTimeZone());
        day.clear();
        day.set(date.get(Calendar.YEAR),date.get(Calendar.MONTH),date.get(Calendar.DAY_OF_MONTH));
        return day.getTimeInMillis();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return page==null ? 0 : page.items.size(); }
        @Override public Item getItem(int i) { return page.items.get(i); }
        @Override public long getItemId(int i) { return i; }
        @Override public View getView(int i,View recycled,ViewGroup parent) {
            Row row=recycled instanceof Row ? (Row)recycled : new Row();
            Item item=getItem(i);
            String day=text.date(item.started,false);
            boolean first=i==0 || !day.equals(text.date(getItem(i-1).started,false));
            row.bind(item,first ? day : null,i==0);
            return row;
        }
    }

    private String interval(Item item) {
        boolean same=text.date(item.started,false).equals(text.date(item.updated,false));
        return time.format(new Date(item.started))+" – "+(same ? time : crossing).format(new Date(item.updated));
    }

    private final class Row extends LinearLayout {
        private final TextView day,type,title,when,status,length,active,issue;
        private final LinearLayout heading,body;
        private final View divider;
        private InspectorArchiveEntry saved;
        private final InspectorRecordingMarks sketch,ticks;
        private Item item;

        Row() {
            super(ui.context);
            setOrientation(VERTICAL);
            day=layout.text("",21,ui.ink,false);
            day.setTypeface(ui.numericSerif);
            heading=ui.sectionHeading(day,false);
            addView(heading);
            layout.line(this,0);
            divider=getChildAt(1);
            body=ui.row();
            body.setGravity(Gravity.CENTER_VERTICAL);
            body.setPadding(0,ui.dp(16),0,ui.dp(16));
            layout.tap(body,"",() -> open(item));
            addView(body);
            android.content.res.Configuration config=getResources().getConfiguration();
            boolean compact=config.fontScale>1.05 || config.screenWidthDp<365;
            sketch=new InspectorRecordingMarks(ui,false);
            LinearLayout.LayoutParams box=layout.lp(compact ? 76 : 94,78);
            box.rightMargin=ui.dp(compact ? 10 : 15);
            body.addView(sketch,box);
            LinearLayout column=ui.column();
            layout.flexible(body,column);
            type=layout.text(ui.s(pv_archive_recordings),12,ui.dark ? 0xff9aeaf3 : 0xff006878,true);
            type.setLetterSpacing(0.045f);
            column.addView(type);
            layout.gap(column,5);
            LinearLayout name=ui.row();
            name.setGravity(Gravity.CENTER_VERTICAL);
            title=layout.text("",17,ui.ink,true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setFontFeatureSettings("tnum");
            layout.flexible(name,title);
            ImageView arrow=ui.icon(R.drawable.pv_chevron,ui.sub);
            arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            name.addView(arrow,layout.lp(14,14));
            column.addView(name);
            when=layout.text("",12,ui.sub,false);
            when.setPadding(0,ui.dp(5),0,0);
            when.setFontFeatureSettings("tnum");
            column.addView(when);
            status=layout.text("",12,InspectorOptics.etch(ui),true);
            status.setPadding(0,ui.dp(5),0,0);
            column.addView(status);
            LinearLayout measures=new LinearLayout(ui.context) {
                @Override protected void onMeasure(int widthSpec,int heightSpec) {
                    // Fit complete readings. A long duration must never break mid-clock.
                    int gap=ui.dp(10);
                    float needed=Layout.getDesiredWidth(length.getText(),length.getPaint())+gap+
                            Layout.getDesiredWidth(active.getText(),active.getPaint());
                    boolean stack=needed>MeasureSpec.getSize(widthSpec);
                    setOrientation(stack ? VERTICAL : HORIZONTAL);
                    active.setPadding(stack ? 0 : gap,stack ? ui.dp(3) : 0,0,0);
                    super.onMeasure(widthSpec,heightSpec);
                }
            };
            measures.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
            measures.setPadding(0,ui.dp(5),0,0);
            length=layout.text("",19,ui.ink,false);
            length.setTypeface(ui.numericSerif);
            length.setFontFeatureSettings("tnum");
            measures.addView(length);
            active=layout.text("",12,ui.sub,true);
            active.setFontFeatureSettings("tnum");
            measures.addView(active,new LinearLayout.LayoutParams(-2,-2));
            column.addView(measures);
            issue=layout.text("",12,ui.sub,false);
            issue.setPadding(0,ui.dp(5),0,0);
            column.addView(issue);
            layout.gap(column,5);
            ticks=new InspectorRecordingMarks(ui,true);
            column.addView(ticks,layout.lp(-1,23));
        }

        void bind(Item value,String date,boolean first) {
            item=value;
            body.setTag("puntivia.libraryEntry."+item.id);
            day.setText(date);
            heading.setPadding(0,first ? 0 : ui.dp(16),0,ui.dp(4));
            heading.setVisibility(date==null ? GONE : VISIBLE);
            divider.setVisibility(date==null ? VISIBLE : GONE);
            if(value.saved!=null) {
                body.setVisibility(GONE);
                body.setTag(null);
                if(saved==null) {
                    saved=new InspectorArchiveEntry(layout,text,true);
                    layout.tap(saved,"",()->open(item));
                    addView(saved);
                }
                saved.setTag("puntivia.savedEntry."+item.id);
                saved.setVisibility(VISIBLE);
                saved.pinned(item.pinned);
                saved.show(value.saved,item.started,item.name,item.match);
                return;
            }
            if(saved!=null) { saved.setVisibility(GONE); saved.setTag(null); }
            body.setVisibility(VISIBLE);
            InspectorArchivePin.indicate(type,ui,item.pinned);
            String span=interval(item);
            title.setText(item.name==null ? span : item.name);
            title.setTextSize(item.name==null ? 15 : 17);
            when.setVisibility(item.name==null ? GONE : VISIBLE);
            when.setText(span);
            status.setVisibility(item.kind==Kind.END ? GONE : VISIBLE);
            status.setText(item.kind==Kind.FULL ? pv_library_limit : pv_library_interrupted);
            long s=item.active/1000;
            String time=s<3600 ? String.format(Locale.ROOT,"%02d:%02d",s/60,s%60) :
                    String.format(Locale.ROOT,"%02d:%02d:%02d",s/3600,s/60%60,s%60);
            active.setText(ui.s(pv_library_active,time));
            display();
            if (!requested.add(item.id)) return;
            int token=generation;
            recording.access(db -> db.preview(value),(preview,error) -> {
                if (closed || generation!=token || !host.runtime.hasConsent()) return;
                if (error!=null) failures.put(value.id,error.getLocalizedMessage());
                else previews.put(value.id,preview);
                // The view which requested this ID may have been recycled while the query ran.
                for(int i=0;i<list.getChildCount();i++) {
                    View child=list.getChildAt(i);
                    if(child instanceof Row && ((Row)child).item==value && value.saved==null) ((Row)child).display();
                }
            });
        }

        private void display() {
            InspectorRecordingPreview preview=previews.get(item.id);
            sketch.display(preview);
            ticks.display(preview);
            length.setText(preview==null || preview.distance==null ? "—" : host.fmt.distance(preview.distance));
            boolean failed=failures.containsKey(item.id);
            issue.setVisibility(failed || (preview!=null && preview.points()==0) ? VISIBLE : GONE);
            issue.setTextColor(failed ? ui.bad : ui.sub);
            issue.setText(failed ? ui.s(pv_library_preview_failed,failures.get(item.id)) : ui.s(pv_library_no_fix));
        }
    }
}

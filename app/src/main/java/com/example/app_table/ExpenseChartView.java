    package com.example.app_table;

    import android.content.Context;
    import android.graphics.Canvas;
    import android.graphics.Paint;
    import android.graphics.Path;
    import android.util.AttributeSet;
    import android.view.MotionEvent;
    import android.view.View;

    import java.util.ArrayList;
    import java.util.List;
    import java.util.Locale;

    /** Диаграмма с несколькими сериями разбивки и выбором конкретной точки/столбца. */
    public class ExpenseChartView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final List<String> labels = new ArrayList<>();
        private final List<String> seriesNames = new ArrayList<>();
        private final List<List<Double>> seriesValues = new ArrayList<>();
        private final List<HitTarget> hitTargets = new ArrayList<>();
        private boolean bar;
        private int selectedLabel = -1;
        private int selectedSeries = -1;
        private float touchDownX;
        private float touchDownY;
        private float legendScrollOffset = 0f;
        private float legendContentWidth = 0f;
        private boolean legendDragging = false;
        private float chartScrollOffset = 0f;
        private float chartContentWidth = 0f;
        private boolean chartDragging = false;
        private static final int[] COLORS = {0xFF3765A5, 0xFFE59A36, 0xFF2E8B72, 0xFF9467BD, 0xFFD45D79, 0xFF6B7280};

        private static class HitTarget {
            int labelIndex, seriesIndex;
            float x, y, radius;
            HitTarget(int labelIndex, int seriesIndex, float x, float y, float radius) {
                this.labelIndex=labelIndex; this.seriesIndex=seriesIndex; this.x=x; this.y=y; this.radius=radius;
            }
        }

        public ExpenseChartView(Context context) { super(context); }
        public ExpenseChartView(Context context, AttributeSet attrs) { super(context, attrs); }

        /** Совместимость со старым способом передачи одного ряда. */
        public void setData(List<String> labels, List<Double> values, boolean bar) {
            List<List<Double>> series = new ArrayList<>(); series.add(values);
            List<String> names = new ArrayList<>(); names.add("Значение");
            setData(labels, names, series, bar);
        }

        public void setData(List<String> labels, List<String> names, List<List<Double>> values, boolean bar) {
            this.labels.clear(); this.seriesNames.clear(); this.seriesValues.clear();
            if (labels != null) this.labels.addAll(labels);
            if (names != null) this.seriesNames.addAll(names);
            if (values != null) for (List<Double> row : values) this.seriesValues.add(row == null ? new ArrayList<>() : new ArrayList<>(row));
            this.bar = bar; selectedLabel=-1; selectedSeries=-1;
            chartScrollOffset = 0f;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            hitTargets.clear();
            if (labels.isEmpty() || seriesValues.isEmpty()) return;
            float left=dp(48), right=getWidth()-dp(12), top=dp(48), bottom=getHeight()-dp(104);
            if(right<=left||bottom<=top)return;
            double dataMin=0, dataMax=0;
            for(List<Double> row:seriesValues) for(Double value:row) if(value!=null&&!value.isNaN()&&!value.isInfinite()) {dataMin=Math.min(dataMin,value);dataMax=Math.max(dataMax,value);}
            if(dataMin<0){double pad=Math.max((dataMax-dataMin)*.1,0.000001);dataMin-=pad;dataMax+=pad;}
            else {dataMin=0;dataMax=dataMax<=0?1:dataMax+Math.max(dataMax*.1,.000001);}
            if(dataMax<=dataMin)dataMax=dataMin+1;
            float zeroY=bottom-(float)((0-dataMin)/(dataMax-dataMin))*(bottom-top);
            float viewportWidth = right - left;
            chartContentWidth = labels.size() >= 10
                    ? Math.max(viewportWidth, labels.size() * dp(58))
                    : viewportWidth;
            float maxChartScroll = Math.max(0f, chartContentWidth - viewportWidth);
            chartScrollOffset = Math.max(0f, Math.min(chartScrollOffset, maxChartScroll));
            float step = chartContentWidth / labels.size();
            float contentRight = left + chartContentWidth;
            paint.setTextSize(dp(9)); paint.setStrokeWidth(dp(1)); paint.setStyle(Paint.Style.STROKE); paint.setColor(0xFFE4E9F0);
            for(int i=0;i<=4;i++){float y=bottom-(bottom-top)*i/4f;canvas.drawLine(left,y,contentRight,y,paint);double value=dataMin+(dataMax-dataMin)*i/4.0;paint.setStyle(Paint.Style.FILL);paint.setColor(0xFF718096);canvas.drawText(String.format(Locale.getDefault(),"%.1f",value),dp(2),y-dp(2),paint);paint.setStyle(Paint.Style.STROKE);paint.setColor(0xFFE4E9F0);}
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(0xFF8A96A5);canvas.drawLine(left,zeroY,contentRight,zeroY,paint);
            paint.setStyle(Paint.Style.FILL);
            int seriesCount=Math.max(1,seriesValues.size());
            int plotSave = canvas.save();
            canvas.clipRect(left, top, right, bottom);
            canvas.translate(-chartScrollOffset, 0f);
            for(int s=0;s<seriesValues.size();s++){
                paint.setColor(COLORS[s%COLORS.length]);
                if(bar){
                    float groupWidth=step*.78f, barWidth=groupWidth/seriesCount;
                    for(int i=0;i<labels.size();i++){
                        Double raw=i<seriesValues.get(s).size()?seriesValues.get(s).get(i):null; if(raw==null)continue;
                        float x=left+i*step+(step-groupWidth)/2+s*barWidth;
                        float y=bottom-(float)((raw-dataMin)/(dataMax-dataMin))*(bottom-top);
                        float center=x+barWidth/2;
                        canvas.drawRoundRect(x,Math.min(y,zeroY),x+Math.max(dp(2),barWidth-dp(2)),Math.max(y,zeroY),dp(2),dp(2),paint);
                        hitTargets.add(new HitTarget(i,s,center,y,Math.max(dp(10),barWidth/2)));
                        if(i==selectedLabel&&s==selectedSeries){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(0xFF111827);canvas.drawRoundRect(x-dp(2),Math.min(y,zeroY)-dp(2),x+barWidth-dp(1),Math.max(y,zeroY)+dp(2),dp(3),dp(3),paint);paint.setStyle(Paint.Style.FILL);paint.setColor(COLORS[s%COLORS.length]);}
                    }
                } else {
                    Path path=new Path(); boolean started=false;
                    for(int i=0;i<labels.size();i++){
                        Double raw=i<seriesValues.get(s).size()?seriesValues.get(s).get(i):null;if(raw==null)continue;
                        float x=left+step*(i+.5f),y=bottom-(float)((raw-dataMin)/(dataMax-dataMin))*(bottom-top);
                        if(!started){path.moveTo(x,y);started=true;}else path.lineTo(x,y);
                        hitTargets.add(new HitTarget(i,s,x,y,dp(13)));
                    }
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2.5f));canvas.drawPath(path,paint);paint.setStyle(Paint.Style.FILL);
                    for(HitTarget target:hitTargets)if(target.seriesIndex==s){paint.setColor(COLORS[s%COLORS.length]);canvas.drawCircle(target.x,target.y,target.labelIndex==selectedLabel&&s==selectedSeries?dp(6):dp(3.5f),paint);if(target.labelIndex==selectedLabel&&s==selectedSeries){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(0xFF111827);canvas.drawCircle(target.x,target.y,dp(8),paint);paint.setStyle(Paint.Style.FILL);}}
                }
            }
            canvas.restoreToCount(plotSave);

            // Подписи X привязаны к центру каждой точки/группы столбцов.
            // Правое выравнивание не даёт тексту смещаться вправо относительно точки.
            // Все подписи рисуются: прокрутка позволяет просмотреть их при большом числе точек.
            paint.setColor(0xFF526174);
            paint.setTextSize(dp(10));
            paint.setStyle(Paint.Style.FILL);
            int labelSave = canvas.save();
            canvas.clipRect(left, bottom, right, getHeight());
            for(int i=0;i<labels.size();i++){
                String label=labels.get(i)==null?"":labels.get(i);
                if(label.length()>22)label=label.substring(0,21)+"…";
                float x=left+step*(i+.5f)-chartScrollOffset;
                float baseline=bottom+dp(15);
                canvas.save();
                canvas.rotate(-45f, x, baseline);
                paint.setTextAlign(Paint.Align.RIGHT);
                canvas.drawText(label, x, baseline, paint);
                canvas.restore();
            }
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.restoreToCount(labelSave);
            drawLegend(canvas,left,dp(30));
            if(selectedLabel>=0&&selectedSeries>=0&&selectedLabel<labels.size()&&selectedSeries<seriesValues.size()){
                List<Double> row=seriesValues.get(selectedSeries);
                Double value=selectedLabel<row.size()?row.get(selectedLabel):null;
                if(value!=null){
                    HitTarget selectedTarget=null;
                    for(HitTarget target:hitTargets){
                        if(target.labelIndex==selectedLabel&&target.seriesIndex==selectedSeries){selectedTarget=target;break;}
                    }
                    if(selectedTarget!=null){
                        String xLabel = labels.get(selectedLabel);
                        String valueText = xLabel + " · " + String.format(Locale.getDefault(),"%.2f",value);
                        paint.setTextSize(dp(11));
                        float tooltipWidth=paint.measureText(valueText)+dp(14);
                        float tooltipHeight=dp(22);
                        float visiblePointX = selectedTarget.x - chartScrollOffset;
                        float tooltipX=Math.max(left,Math.min(right-tooltipWidth,visiblePointX-tooltipWidth/2));
                        float tooltipBottom=selectedTarget.y-dp(10);
                        float tooltipTop=tooltipBottom-tooltipHeight;
                        paint.setStyle(Paint.Style.FILL);
                        paint.setColor(0xEE202B3A);
                        canvas.drawRoundRect(tooltipX,tooltipTop,tooltipX+tooltipWidth,tooltipBottom,dp(6),dp(6),paint);
                        paint.setColor(0xFFFFFFFF);
                        canvas.drawText(valueText,tooltipX+dp(7),tooltipBottom-dp(7),paint);
                    }
                }
            }
        }

        private void drawLegend(Canvas canvas,float left,float top){
            paint.setTextSize(dp(12));
            paint.setStyle(Paint.Style.FILL);
            float x=left;
            legendContentWidth=0f;
            for(String name:seriesNames){
                String shown=name==null?"":name;
                legendContentWidth+=dp(28)+paint.measureText(shown);
            }
            float viewportWidth=Math.max(0,getWidth()-left-dp(12));
            float maxScroll=Math.max(0,legendContentWidth-viewportWidth);
            legendScrollOffset=Math.max(0,Math.min(legendScrollOffset,maxScroll));
            int save=canvas.save();
            canvas.clipRect(left,0,getWidth()-dp(8),dp(38));
            canvas.translate(-legendScrollOffset,0);
            for(int i=0;i<seriesNames.size();i++){
                String name=seriesNames.get(i)==null?"":seriesNames.get(i);
                paint.setColor(COLORS[i%COLORS.length]);
                canvas.drawCircle(x+dp(5),top-dp(12),dp(5),paint);
                paint.setColor(0xFF596579);
                canvas.drawText(name,x+dp(14),top-dp(9),paint);
                x+=dp(28)+paint.measureText(name);
            }
            canvas.restoreToCount(save);
        }

        @Override public boolean onTouchEvent(MotionEvent event){
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    touchDownX=event.getX();
                    touchDownY=event.getY();
                    legendDragging=false;
                    chartDragging=false;
                    if(touchDownY>dp(38) && labels.size()>=10
                            && chartContentWidth>getWidth()-dp(60) && getParent()!=null){
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if(touchDownY>dp(38) && touchDownY<getHeight()-dp(42) && labels.size()>=10
                            && chartContentWidth>getWidth()-dp(60)){
                        float delta=touchDownX-event.getX();
                        if(Math.abs(delta)>dp(3)){
                            chartDragging=true;
                            float viewportWidth=Math.max(0,getWidth()-dp(60));
                            float maxScroll=Math.max(0,chartContentWidth-viewportWidth);
                            chartScrollOffset=Math.max(0,Math.min(maxScroll,chartScrollOffset+delta));
                            touchDownX=event.getX();
                            invalidate();
                            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        return true;
                    }
                    if(touchDownY<=dp(38)&&legendContentWidth>getWidth()-dp(60)){
                        float delta=touchDownX-event.getX();
                        if(Math.abs(delta)>dp(3)){
                            legendDragging=true;
                            float viewportWidth=Math.max(0,getWidth()-dp(60));
                            float maxScroll=Math.max(0,legendContentWidth-viewportWidth);
                            legendScrollOffset=Math.max(0,Math.min(maxScroll,legendScrollOffset+delta));
                            touchDownX=event.getX();
                            invalidate();
                        }
                        return true;
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if(chartDragging){chartDragging=false;if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);performClick();return true;}
                    if(legendDragging){performClick();return true;}
                    if(touchDownY<=dp(38)){
                        // Легенда не выбирает точки; касание вне данных снимает выделение.
                        selectedLabel=-1;selectedSeries=-1;invalidate();performClick();return true;
                    }
                    HitTarget nearest=null;
                    float best=Float.MAX_VALUE;
                    for(HitTarget target:hitTargets){
                        float dx=event.getX()-(target.x-chartScrollOffset),dy=event.getY()-target.y;
                        float distance=(float)Math.sqrt(dx*dx+dy*dy);
                        if(distance<=Math.max(target.radius,dp(18))&&distance<best){best=distance;nearest=target;}
                    }
                    if(nearest!=null){
                        selectedLabel=nearest.labelIndex;selectedSeries=nearest.seriesIndex;
                    }else{
                        selectedLabel=-1;selectedSeries=-1;
                    }
                    invalidate();
                    if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                    performClick();return true;
                case MotionEvent.ACTION_CANCEL:
                    legendDragging=false;
                    chartDragging=false;
                    if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
                default:
                    return true;
            }
        }
        @Override public boolean performClick(){super.performClick();return true;}
        private float dp(float value){return value*getResources().getDisplayMetrics().density;}
    }

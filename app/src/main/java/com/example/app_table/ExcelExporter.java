package com.example.app_table;

import android.content.Context;
import android.net.Uri;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Минимальный генератор настоящего XLSX (Office Open XML), без сторонних библиотек. */
public final class ExcelExporter {
    private ExcelExporter() {}

    public static void write(Context context, Uri uri, String categoryName,
                             List<ExpenseEntity> expenses,
                             List<ExpenseFieldDefinitionEntity> fields,
                             Map<Integer, Map<Integer, ExpenseFieldValueEntity>> values,
                             List<ConstantEntity> constants) throws Exception {
        try (OutputStream raw = context.getContentResolver().openOutputStream(uri);
             ZipOutputStream zip = new ZipOutputStream(raw)) {
            if (raw == null) throw new IllegalStateException("Не удалось открыть файл для записи");
            put(zip, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                    "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                    "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                    "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                    "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                    "<Override PartName=\"/xl/worksheets/sheet2.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" +
                    "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>" +
                    "</Types>");
            put(zip, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>");
            put(zip, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"><Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/><Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet2.xml\"/><Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/></Relationships>");
            put(zip, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets><sheet name=\"" + esc(sheetName(categoryName)) + "\" sheetId=\"1\" r:id=\"rId1\"/><sheet name=\"Параметры\" sheetId=\"2\" r:id=\"rId2\"/></sheets><calcPr calcMode=\"auto\" fullCalcOnLoad=\"1\" forceFullCalc=\"1\"/></workbook>");
            put(zip, "xl/styles.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                    "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font><font><b/><color rgb=\"FFFFFFFF\"/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts><fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"solid\"><fgColor rgb=\"FF3765A5\"/><bgColor indexed=\"64\"/></patternFill></fill></fills><borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs><cellXfs count=\"2\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/><xf numFmtId=\"0\" fontId=\"1\" fillId=\"1\" borderId=\"0\" applyFont=\"1\" applyFill=\"1\"/></cellXfs></styleSheet>");

            StringBuilder data = new StringBuilder(xmlStart());
            data.append("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><sheetFormatPr defaultRowHeight=\"18\"/><sheetData>");
            data.append("<row r=\"1\">");
            List<String> headers = new ArrayList<>();
            headers.add("Название карточки");
            for (ExpenseFieldDefinitionEntity f : fields) headers.add(f.name == null ? "Поле" : f.name);
            headers.add("Комментарий");
            for (int c=0;c<headers.size();c++) data.append(inlineCell(cell(c+1,1), headers.get(c), 1));
            data.append("</row>");

            // Формулы ссылаются на значения параметров на отдельном листе.
            // Абсолютные ссылки не смещаются при копировании формул в Excel.
            Map<String, String> constantCells = new HashMap<>();
            for (int i=0;i<constants.size();i++) {
                ConstantEntity constant = constants.get(i);
                if (constant.name != null) {
                    constantCells.put(key(constant.name), "'Параметры'!$B$"+(i+2));
                }
            }
            Map<String, Integer> fieldColumns = new HashMap<>();
            for (int i=0;i<fields.size();i++) {
                ExpenseFieldDefinitionEntity field = fields.get(i);
                int column = i+2; // A — название карточки, поля начинаются с B.
                if (field.name != null) fieldColumns.put(key(field.name), column);
                if (field.fieldKey != null) fieldColumns.put(key(field.fieldKey), column);
            }
            for (int r=0;r<expenses.size();r++) {
                ExpenseEntity e=expenses.get(r); int row=r+2;
                data.append("<row r=\"").append(row).append("\">");
                data.append(inlineCell("A"+row, "Расход №"+(r+1), 0));
                Map<Integer, ExpenseFieldValueEntity> rowValues=values.get(e.id);
                for (int i=0;i<fields.size();i++) {
                    ExpenseFieldDefinitionEntity f=fields.get(i); String ref=cell(i+2,row);
                    ExpenseFieldValueEntity v=rowValues==null?null:rowValues.get(f.id);
                    if (v==null) { data.append(inlineCell(ref,"",0)); continue; }
                    if (v.formulaExpression!=null && !v.formulaExpression.trim().isEmpty()) {
                        String formula=convertFormula(v.formulaExpression, fieldColumns, constantCells, row);
                        String cached=v.getCalculatedValue();
                        data.append("<c r=\"").append(ref).append("\"><f>").append(esc(formula)).append("</f><v>").append(isNumber(cached)?normalizeNumber(cached):"0").append("</v></c>");
                    } else if ("NUMBER".equalsIgnoreCase(f.fieldType) && isNumber(v.value)) data.append(numberCell(ref,normalizeNumber(v.value),0));
                    else data.append(inlineCell(ref,v.value==null?"":v.value,0));
                }
                String commentColumn = colName(fields.size()+2);
                data.append(inlineCell(commentColumn+row, e.description == null ? "" : e.description, 0));
                data.append("</row>");
            }
            data.append("</sheetData><autoFilter ref=\"A1:").append(colName(headers.size())).append(Math.max(1,expenses.size()+1)).append("\"/></worksheet>");
            put(zip,"xl/worksheets/sheet1.xml",data.toString());

            StringBuilder params=new StringBuilder(xmlStart()).append("<sheetData><row r=\"1\">")
                    .append(inlineCell("A1","Название параметра",1))
                    .append(inlineCell("B1","Значение",1))
                    .append(inlineCell("C1","Единица измерения",1)).append("</row>");
            for(int i=0;i<constants.size();i++){
                ConstantEntity c=constants.get(i); int r=i+2;
                params.append("<row r=\"").append(r).append("\">")
                        .append(inlineCell("A"+r,c.name,0));
                if(isNumber(c.value)) params.append(numberCell("B"+r,normalizeNumber(c.value),0));
                else params.append(inlineCell("B"+r,c.value,0));
                params.append(inlineCell("C"+r,c.unit,0)).append("</row>");
            }
            params.append("</sheetData><autoFilter ref=\"A1:C").append(Math.max(1,constants.size()+1)).append("\"/></worksheet>");
            put(zip,"xl/worksheets/sheet2.xml",params.toString());
        }
    }

    private static String convertFormula(String source, Map<String,Integer> fields, Map<String,String> constants, int row) {
        String s=source.trim(); if(s.startsWith("="))s=s.substring(1);
        Matcher m=Pattern.compile("\\[([^\\]]+)\\]").matcher(s); StringBuffer out=new StringBuffer();
        while(m.find()){String name=key(m.group(1));String replacement;
            if(fields.containsKey(name)) replacement=cell(fields.get(name),row);
            else if(constants.containsKey(name)) replacement=constants.get(name);
            else throw new IllegalArgumentException("Не удалось экспортировать ссылку ["+m.group(1)+"]: поле или параметр не найден.");
            m.appendReplacement(out,Matcher.quoteReplacement(replacement));}
        m.appendTail(out); return out.toString();
    }
    private static String xmlStart(){return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">";}
    private static void put(ZipOutputStream z,String name,String text)throws Exception{z.putNextEntry(new ZipEntry(name));z.write(text.getBytes(StandardCharsets.UTF_8));z.closeEntry();}
    private static String inlineCell(String ref,String value,int style){return "<c r=\""+ref+"\" t=\"inlineStr\" s=\""+style+"\"><is><t xml:space=\"preserve\">"+esc(value==null?"":value)+"</t></is></c>";}
    private static String numberCell(String ref,String value,int style){return "<c r=\""+ref+"\" s=\""+style+"\"><v>"+value+"</v></c>";}
    private static String esc(String s){if(s==null)return "";return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&apos;");}
    private static boolean isNumber(String s){if(s==null)return false;try{Double.parseDouble(s.trim().replace(',','.'));return true;}catch(Exception e){return false;}}
    private static String normalizeNumber(String s){return s==null?"0":s.trim().replace(',','.');}
    private static String key(String s){return s==null?"":s.trim().toLowerCase(Locale.ROOT);}
    private static String cell(int col,int row){return colName(col)+row;}
    private static String colName(int n){StringBuilder b=new StringBuilder();while(n>0){int r=(n-1)%26;b.insert(0,(char)('A'+r));n=(n-1)/26;}return b.toString();}
    private static String sheetName(String s){String n=s==null||s.trim().isEmpty()?"Расходы":s.replaceAll("[\\[\\]:*?/\\\\]","_");return n.length()>31?n.substring(0,31):n;}
}

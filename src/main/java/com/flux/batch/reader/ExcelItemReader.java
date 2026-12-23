package com.flux.batch.reader;

import com.flux.dto.DataPacket;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.apache.poi.xssf.model.SharedStrings;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.item.support.AbstractItemCountingItemStreamItemReader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamReader;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;

@Component
@StepScope
public class ExcelItemReader extends AbstractItemCountingItemStreamItemReader<DataPacket> {
    private final String filePath;
    private final boolean header;
    private OPCPackage workbook;
    private InputStream sheet;
    private XMLStreamReader xml;
    private SharedStrings strings;

    public ExcelItemReader(@Value("#{jobParameters['filePath']}") String filePath,
                           @Value("#{jobParameters['header'] ?: 'false'}") boolean header) {
        setName("excelItemReader");
        this.filePath = filePath;
        this.header = header;
    }

    @Override
    protected void doOpen() throws Exception {
        if (filePath == null || filePath.isBlank()) throw new IllegalStateException("filePath is required");
        workbook = OPCPackage.open(filePath, PackageAccess.READ);
        try {
            XSSFReader reader = new XSSFReader(workbook, true);
            strings = reader.getSharedStringsTable();
            sheet = reader.getSheetsData().next();
            XMLInputFactory factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            xml = factory.createXMLStreamReader(sheet);
            if (header) nextRow();
        } catch (Exception ex) {
            doClose();
            throw ex;
        }
    }

    // Preserve column offsets even when blank cells are absent from the XML.
    private String[] nextRow() throws Exception {
        String[] row = new String[27];
        int column = -1;
        String type = null;
        while (xml.hasNext()) {
            xml.next();
            if (xml.isEndElement() && "row".equals(xml.getLocalName())) return row;
            if (!xml.isStartElement()) continue;
            switch (xml.getLocalName()) {
                case "c" -> {
                    type = xml.getAttributeValue(null, "t");
                    String ref = xml.getAttributeValue(null, "r");
                    column = ref == null ? column+1 : CellReference.convertColStringToIndex(
                            ref.substring(0, letters(ref)));
                }
                case "v", "t" -> {
                    if (column < 0 || column >= row.length) continue;
                    String value = xml.getElementText();
                    if ("s".equals(type)) value = strings.getItemAt(Integer.parseInt(value)).getString();
                    if ("e".equals(type)) throw new IllegalStateException("Excel error: " + value);
                    row[column] = row[column] == null ? value : row[column] + value;
                }
            }
        }
        return null;
    }

    private static int letters(String ref) {
        int n = 0;
        while (n < ref.length() && Character.isLetter(ref.charAt(n))) n++;
        return n;
    }

    @Override
    protected DataPacket doRead() throws Exception {
        String[] row = nextRow();
        if (row == null) return null;
        if (row[0] == null || row[0].isBlank() || row[1] == null)
            throw new IllegalStateException("Missing station or date at data row " + getCurrentItemCount());
        var values = new ArrayList<Double>(Collections.nCopies(24, null));
        for (int h=0; h<24; h++) {
            String value = row[h+3];
            if (value != null && !value.isBlank()) {
                double number = Double.parseDouble(value);
                if (!Double.isFinite(number)) throw new IllegalStateException("Non-finite observation");
                values.set(h, number);
            }
        }
        // Excel may serialize numeric YYYYMMDD cells in scientific notation.
        String date = new java.math.BigDecimal(row[1]).toBigIntegerExact().toString();
        if (date.length() != 8) throw new IllegalStateException("Expected YYYYMMDD: " + row[1]);
        return DataPacket.builder().targetId(row[0])
                .referenceDate(date).type("STANDARD").payload(values).build();
    }

    @Override
    protected void doClose() throws Exception {
        try (OPCPackage pkg = workbook; InputStream input = sheet) {
            if (xml != null) xml.close();
        } finally {
            strings = null;
            xml = null;
            sheet = null;
            workbook = null;
        }
    }
}

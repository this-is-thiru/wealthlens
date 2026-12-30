package com.thiru.wealthlens.portfolio.importing.service.parser.model;

import com.thiru.wealthlens.portfolio.importing.dto.SheetRefusal;
import com.thiru.wealthlens.portfolio.importing.dto.SheetRefusal.Reason;
import com.thiru.wealthlens.shared.dto.InputRecord;
import com.thiru.wealthlens.shared.dto.InputRecords;
import com.thiru.wealthlens.shared.dto.enums.ExcelDataType;
import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.springframework.web.multipart.MultipartFile;

public abstract class AbstractRequestParser<RequestType> implements RequestParser<RequestType> {

    private static final String EXCEL_TYPE = "text/xls";
    private static final String EXCEL_TYPE1 = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";


    protected abstract Map<String, ExcelDataType> simpleDataTypeMap();

    /** The columns a row cannot be read without; the others may be left out of the sheet. */
    protected abstract List<String> neededColumns();

    protected abstract RequestType toRequest(InputRecord inputRecord);

    @Override
    public List<SheetRow<RequestType>> parse(MultipartFile file) {

        validateFile(file);

        // Excel parser
        ExcelParser excelParser = this.getExcelParser();
        InputRecords parsedRecords = excelParser.parse(file, this.simpleDataTypeMap());
        requireColumns(parsedRecords);
        return parseRequests(parsedRecords);
    }

    private static void validateFile(MultipartFile file) {
        if (file.isEmpty()) {
            throw SheetRefusal.of(Reason.FILE_EMPTY, "The file is empty; save the filled-in template again");
        }
        if (!isValidExcelFile(file)) {
            throw SheetRefusal.of(Reason.NOT_A_WORKBOOK, "Invalid file format");
        }
    }

    private static boolean isValidExcelFile(MultipartFile file) {
        return EXCEL_TYPE.equals(file.getContentType()) || EXCEL_TYPE1.equals(file.getContentType());
    }


    private void requireColumns(InputRecords records) {
        if (records.getHeaders() == null) {
            return;
        }
        neededColumns().stream().filter(column -> !records.getHeaders().contains(column)).findFirst().ifPresent(missing -> {
            throw SheetRefusal.ofColumn(Reason.COLUMN_MISSING, missing, "The sheet has no " + missing + " column");
        });
    }

    private List<SheetRow<RequestType>> parseRequests(InputRecords records) {
        return TCollectionUtil.map(sanitizeRecords(records), record -> new SheetRow<>(record.getRecordNumber(), toRequest(record)));
    }

    private static List<InputRecord> sanitizeRecords(InputRecords records) {
        List<InputRecord> inputRecords = records.getRecords();
        return TCollectionUtil.filter(inputRecords, filterOutRecord());
    }

    private static Predicate<InputRecord> filterOutRecord() {
        return inputRecord -> inputRecord != null && inputRecord.getRecord() != null;
    }
}

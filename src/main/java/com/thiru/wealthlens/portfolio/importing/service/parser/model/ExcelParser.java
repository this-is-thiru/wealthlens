package com.thiru.wealthlens.portfolio.importing.service.parser.model;

import com.thiru.wealthlens.shared.dto.InputRecords;
import com.thiru.wealthlens.shared.dto.enums.ExcelDataType;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

public interface ExcelParser {
    InputRecords parse(MultipartFile file, Map<String, ExcelDataType> dataTypeMap);
}

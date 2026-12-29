package com.thiru.wealthlens.portfolio.importing.service.parser.model;

import java.util.List;
import org.springframework.web.multipart.MultipartFile;

public interface RequestParser<RequestType> {

    List<SheetRow<RequestType>> parse(MultipartFile file);

    ExcelParser getExcelParser();

}

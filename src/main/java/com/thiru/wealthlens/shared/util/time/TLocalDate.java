package com.thiru.wealthlens.shared.util.time;

import com.thiru.wealthlens.shared.util.collection.TCollectionUtil;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import lombok.experimental.UtilityClass;

@UtilityClass
public class TLocalDate {

    public static final String TIME_ZONE_IST = "Asia/Kolkata";


    public static String convertToString(LocalDate date) {
        return date.toString();
    }

    public static LocalDate convertToDate(String date) {

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(TCollectionUtil.DATE_FORMAT);
        return LocalDate.parse(date, formatter);
    }

    public static LocalDateTime convertToDateTime(String date) {

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(TCollectionUtil.DATE_TIME_FORMAT);
        return LocalDateTime.parse(date, formatter);
    }}

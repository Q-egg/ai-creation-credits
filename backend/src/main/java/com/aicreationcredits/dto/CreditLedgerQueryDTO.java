package com.aicreationcredits.dto;

import lombok.Data;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;

import static com.aicreationcredits.constants.SystemConstants.*;

@Data
public class CreditLedgerQueryDTO {
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate from;

    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    private LocalDate to;

    private Integer type;
    private int current = DEFAULT_PAGE_NUM;
    private int size = MAX_PAGE_SIZE;
}

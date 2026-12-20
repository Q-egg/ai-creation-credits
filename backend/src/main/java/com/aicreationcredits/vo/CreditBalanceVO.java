package com.aicreationcredits.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreditBalanceVO {

    private Long availablePoints;
    private Long frozenPoints;
}

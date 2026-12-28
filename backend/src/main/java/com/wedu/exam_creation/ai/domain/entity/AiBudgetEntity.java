package com.wedu.exam_creation.ai.domain.entity;

import java.math.BigDecimal;
import lombok.Data;

@Data
public class AiBudgetEntity {
    private String id = "global";
    private long revision;
    private BigDecimal monthlyBudgetUsd;
    private Long monthlyTokenQuota;
}

package com.aicreationcredits.vo;

import lombok.Value;

import static com.aicreationcredits.constants.CreditConstants.*;

@Value
public class UserRewardsVO {
    int signPoints = SIGN_POINTS;
    int registrationPoints = REGISTRATION_POINTS;
    int firstImagePoints = FIRST_IMAGE_POINTS;
    String date;
    boolean signed;
    boolean registrationGranted;
    boolean firstImageGranted;
    boolean hasCreated;
}

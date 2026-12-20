package com.aicreationcredits.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.OptBoolean;
import lombok.Data;

import java.time.LocalDate;

@Data
public class UserProfileDTO {
    private String nickName;
    private String icon;
    private String introduce;
    private String city;
    private String cover;
    private Boolean gender;

    @JsonFormat(pattern = "uuuu-MM-dd", lenient = OptBoolean.FALSE)
    private LocalDate birthday;

    // PATCH 省略字段时保留原值，显式传 null 时清空。
    @JsonIgnore
    private boolean genderProvided;
    @JsonIgnore
    private boolean birthdayProvided;

    public void setGender(Boolean gender) {
        this.gender = gender;
        genderProvided = true;
    }

    public void setBirthday(LocalDate birthday) {
        this.birthday = birthday;
        birthdayProvided = true;
    }
}
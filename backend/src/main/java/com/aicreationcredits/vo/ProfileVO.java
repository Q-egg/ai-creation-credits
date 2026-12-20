package com.aicreationcredits.vo;

import lombok.Data;

import java.util.List;

@Data
public class ProfileVO {
    private long id;
    private String publicNo;
    private String nickName;
    private String icon;
    private String city;
    private String introduce;
    private String cover;
    private boolean following;
    private boolean followsMe;
    private boolean blocked;
    private boolean blockedMe;
    private Long fans;
    private Long followee;
    private Long postCount;
    private Long received;
    private Boolean hasUpdates;
    private Integer pinLimit;
    private List<String> visibleLists;

    public boolean isMutual() {
        return following && followsMe;
    }
}

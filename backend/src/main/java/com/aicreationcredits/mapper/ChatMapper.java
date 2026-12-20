package com.aicreationcredits.mapper;

import com.aicreationcredits.vo.ChatVO;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ChatMapper {
    List<Long> sharedWith(@Param("post") long post);
    List<ChatVO.Conversation> conversations(@Param("viewer") long viewer);
    boolean waiting(@Param("viewer") long viewer, @Param("peer") long peer);
    void send(ChatVO.Message message);
    void delivered(@Param("viewer") long viewer, @Param("peer") long peer, @Param("id") long id);
    List<ChatVO.Message> messages(@Param("viewer") long viewer, @Param("peer") long peer,
                                   @Param("before") Long before, @Param("size") int size);
    ChatVO.Message picture(@Param("viewer") long viewer, @Param("id") long id);
    ChatVO.Message message(@Param("viewer") long viewer, @Param("id") long id);
    int settings(@Param("viewer") long viewer, @Param("peer") long peer,
                 @Param("action") String action, @Param("active") boolean active);
    int read(@Param("viewer") long viewer, @Param("peer") long peer, @Param("id") long id);
    int recall(@Param("viewer") long viewer, @Param("id") long id);
    int hideMessage(@Param("viewer") long viewer, @Param("id") long id);
    int unreadFollows(@Param("viewer") long viewer);
    int unreadReactions(@Param("viewer") long viewer);
    List<ChatVO.Notice> follows(@Param("viewer") long viewer, @Param("offset") int offset);
    List<ChatVO.Notice> reactions(@Param("viewer") long viewer, @Param("offset") int offset);
    void readFollows(@Param("viewer") long viewer);
    void readReactions(@Param("viewer") long viewer);
}

package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.ChatDTO;
import com.aicreationcredits.mapper.ChatMapper;
import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.service.ImagePreviews;
import com.aicreationcredits.vo.ChatVO;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.PostVO;
import com.aicreationcredits.vo.ProfileVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static com.aicreationcredits.exception.CommunityException.id;
import static com.aicreationcredits.exception.CommunityException.require;
import static com.aicreationcredits.utils.UserHolder.viewerId;

@Service
@RequiredArgsConstructor
public class ChatService {
    private static final Set<String> KINDS = Set.of("TEXT", "EMOJI", "PHOTO", "POST", "ASSET");
    private static final Set<String> SETTINGS = Set.of("PIN", "MUTE", "HIDE", "CLEAR", "HIDE_CLEAR");
    private final ChatMapper chat;
    private final SocialService social;
    private final PostMapper posts;
    private final CommunityImages images;
    private final InboxEvents events;

    public ChatVO.Inbox inbox() {
        long viewer = viewerId();
        List<ChatVO.Conversation> conversations = chat.conversations(viewer);
        int follows = chat.unreadFollows(viewer);
        int reactions = chat.unreadReactions(viewer);
        int unread = conversations.stream().filter(item -> !item.isMuted()).mapToInt(ChatVO.Conversation::getUnread).sum();
        return new ChatVO.Inbox(conversations, reactions, follows, follows + reactions + unread);
    }

    public List<ChatVO.Notice> notices(String kind, int current) {
        require(current > 0 && current <= 1_000_000, "分页参数无效");
        int offset = (current - 1) * 30;
        require("FOLLOW".equals(kind) || "REACTION".equals(kind), "通知类型无效");
        return "FOLLOW".equals(kind) ? chat.follows(viewerId(), offset) : chat.reactions(viewerId(), offset);
    }

    public void readNotices(String kind) {
        require("FOLLOW".equals(kind) || "REACTION".equals(kind), "通知类型无效");
        if ("FOLLOW".equals(kind)) chat.readFollows(viewerId());
        else chat.readReactions(viewerId());
        events.changed(viewerId());
    }

    private boolean waitingForReply(ProfileVO peer) {
        return !peer.isMutual() && chat.waiting(viewerId(), peer.getId());
    }

    @Transactional(readOnly = true)
    public ChatVO.Thread thread(long other, Long before, int size) {
        long viewer = viewerId();
        require(size > 0 && size <= 50 && (before == null || before > 0), "分页参数无效");
        ProfileVO peer = social.peer(other);
        List<ChatVO.Message> messages = chat.messages(viewer, other, before, size);
        Collections.reverse(messages);
        boolean canSend = !peer.isBlocked() && !peer.isBlockedMe() && !waitingForReply(peer);
        return new ChatVO.Thread(peer, canSend, messages);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ChatVO.Message send(long other, ChatDTO form, MultipartFile upload) {
        String kind = upload == null ? form.getKind() : "PHOTO";
        require(kind != null && KINDS.contains(kind), "请选择消息类型");
        ChatVO.Message message = new ChatVO.Message();
        message.setKind(kind);
        message.setSenderId(viewerId());
        message.setRecipientId(other);
        if ("TEXT".equals(kind) || "EMOJI".equals(kind)) {
            String text = form.getText() == null ? "" : form.getText().strip();
            require(!text.isBlank() && text.codePointCount(0, text.length()) <= 2000, "消息须为 1～2000 字");
            message.setText(text);
        } else if ("PHOTO".equals(kind)) {
            require(upload != null, "请上传图片");
            message.setPicture(images.photo(upload));
        } else if ("ASSET".equals(kind)) {
            message.setPicture(images.ownAsset(id(form.getAssetId())));
        }

        ProfileVO peer = social.lockPair(other);
        require(!peer.isBlocked() && !peer.isBlockedMe(), "当前无法向对方发送消息");
        require(!waitingForReply(peer), "对方回复后才能继续发送消息");
        if ("POST".equals(kind)) {
            PostVO post = posts.detail(viewerId(), id(form.getPostId()));
            require(post != null && !"SELF".equals(post.getVisibility()), "该作品暂不可分享");
            message.setPostId(post.getId());
        }
        chat.send(message);
        long messageId = id(message.getId());
        chat.delivered(viewerId(), other, messageId);
        events.changed(viewerId(), other);
        return chat.message(viewerId(), messageId);
    }

    public ImageDownloadVO picture(long message) {
        ChatVO.Message item = chat.picture(viewerId(), message);
        return item == null ? null : ImagePreviews.jpeg(item.getPicture());
    }

    public void settings(long other, String action, boolean active) {
        require(SETTINGS.contains(action), "未知的会话操作");
        require(chat.settings(viewerId(), other, action, active) > 0, "会话不存在");
        events.changed(viewerId());
    }

    public void read(long other, long through) {
        require(through > 0, "消息编号无效");
        if (chat.read(viewerId(), other, through) > 0) events.changed(viewerId());
    }

    @Transactional
    public void recall(long message) {
        long viewer = viewerId();
        ChatVO.Message item = chat.message(viewer, message);
        require(item != null && item.getSenderId() == viewer, "只能撤回自己发出的消息");
        require(chat.recall(viewer, message) == 1, "消息已撤回或已超过 2 分钟");
        events.changed(viewer, item.getRecipientId());
    }

    public void remove(long message) {
        require(chat.hideMessage(viewerId(), message) == 1, "消息不存在");
        events.changed(viewerId());
    }
}

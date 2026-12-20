package com.aicreationcredits.mq;

import com.aicreationcredits.entity.CreditClaim;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static com.aicreationcredits.constants.CreditConstants.CLAIM_PENDING;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CreditClaimMessage {

    private long claimId;
    private long userId;
    private long activityId;
    private int grantPoints;
    private int activityType;
    private long acceptedAt;

    public String pendingMember() {
        return claimId + "|" + userId + "|" + activityId + "|" + grantPoints + "|" + activityType + "|" + acceptedAt;
    }

    public static CreditClaimMessage fromPendingMember(String member) {
        String[] parts = member.split("\\|", -1);
        if (parts.length != 6) {
            throw new IllegalArgumentException("无效的点数领取待投递记录");
        }
        return new CreditClaimMessage(Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2]),
                Integer.parseInt(parts[3]), Integer.parseInt(parts[4]), Long.parseLong(parts[5]));
    }

    public static CreditClaimMessage fromClaim(CreditClaim claim, int activityType) {
        return new CreditClaimMessage(claim.getId(), claim.getUserId(), claim.getActivityId(), claim.getGrantPoints(),
                activityType, claim.getAcceptTime().toInstant(ZoneOffset.UTC).toEpochMilli());
    }

    public CreditClaim toClaim() {
        CreditClaim claim = new CreditClaim();
        claim.setId(claimId);
        claim.setUserId(userId);
        claim.setActivityId(activityId);
        claim.setGrantPoints(grantPoints);
        claim.setStatus(CLAIM_PENDING);
        claim.setAcceptTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(acceptedAt), ZoneOffset.UTC));
        return claim;
    }
}

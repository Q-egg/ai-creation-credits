package com.aicreationcredits.service.impl;

import com.aicreationcredits.client.SmsCodeClient;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.dto.LoginFormDTO;
import com.aicreationcredits.dto.UserProfileDTO;
import com.aicreationcredits.entity.User;
import com.aicreationcredits.entity.UserInfo;
import com.aicreationcredits.infra.PasswordEncoder;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.service.ICreditsClaimService;
import com.aicreationcredits.service.AdminLog;
import com.aicreationcredits.service.PublicNumbers;
import com.aicreationcredits.service.IUserInfoService;
import com.aicreationcredits.service.IUserService;
import com.aicreationcredits.utils.RegexUtils;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.UserRewardsVO;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;

import cn.hutool.core.lang.UUID;
import cn.hutool.core.util.RandomUtil;
import cn.hutool.core.util.StrUtil;

import org.springframework.data.redis.connection.BitFieldSubCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.annotation.Resource;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static com.aicreationcredits.constants.CreditConstants.*;
import static com.aicreationcredits.constants.RedisConstants.*;
import static com.aicreationcredits.constants.SystemConstants.USER_NICK_NAME_PREFIX;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author G-egg
 * @since 2026-11-26
 */
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements IUserService {


    private static final SecureRandom CODE_RANDOM = new SecureRandom();

    @Resource
    private SmsCodeClient sms;

    @Resource
    private AdminLog adminLog;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Resource
    private IUserInfoService userInfoService;

    @Resource
    private TransactionTemplate transactionTemplate;

    @Resource
    private CreditClaimMapper creditMapper;

    @Resource
    private ICreditsClaimService credits;

    private static final Set<String> AVATARS = Set.of("", "/imgs/redesign/snow-lake.webp", "/imgs/spring/alpine-dawn.webp",
            "/imgs/spring/spring-meadow.webp", "/imgs/spring/canal-blossom.webp", "/imgs/spring/moonlit-ridge.webp");

    private static final Set<String> COVERS = Set.of("/imgs/spring/alpine-dawn.webp", "/imgs/spring/mist-lake.webp",
            "/imgs/spring/canal-blossom.webp", "/imgs/spring/spring-meadow.webp", "/imgs/redesign/salt-arch.webp",
            "/imgs/spring/moonlit-ridge.webp", "/imgs/v2/alpine-lake.png");

    @Value("${dev.experience-enabled:false}")
    private boolean experienceEnabled;

    private static final ZoneOffset BEIJING = ZoneOffset.ofHours(8);

    private static final DefaultRedisScript<Long> SAVE_SESSION_SCRIPT =
            new DefaultRedisScript<>(
                    "redis.call('HSET', KEYS[1], 'id', ARGV[1], 'version', ARGV[2]) "
                            + "return redis.call('EXPIRE', KEYS[1], ARGV[3])",
                    Long.class);

    // 同一验证码的登录、重置共用错误次数。首次出错后存为 六位原码:次数，保持原到期时间。
    private static final DefaultRedisScript<Long> CONSUME_CODE_SCRIPT =
            new DefaultRedisScript<>(
                    "local value = redis.call('GET', KEYS[1]) "
                            + "if not value then return 0 end "
                            + "local code = string.sub(value, 1, 6) "
                            + "if code == ARGV[1] then return redis.call('DEL', KEYS[1]) end "
                            + "local failures = (tonumber(string.sub(value, 8)) or 0) + 1 "
                            + "if failures >= 5 then redis.call('DEL', KEYS[1]) "
                            + "else redis.call('SET', KEYS[1], code .. ':' .. failures, 'KEEPTTL') end "
                            + "return 0",
                    Long.class);

    @Override
    public Result<Void> sendCode(String phone) {
        if (RegexUtils.isPhoneInvalid(phone)) return Result.fail("手机号格式错误");
        if (!sms.isConfigured()) return Result.fail("验证码服务未配置");
        if (!Boolean.TRUE.equals(stringRedisTemplate.opsForValue()
                .setIfAbsent(LOGIN_CODE_LIMIT_KEY + phone, "1", 60, TimeUnit.SECONDS))) {
            return Result.fail("请在上次申请 60 秒后重试");
        }

        String code = String.format(Locale.ROOT, "%06d", CODE_RANDOM.nextInt(1_000_000));
        if (!sms.send(phone, code)) return Result.fail("验证码发送失败，请稍后重试");
        stringRedisTemplate.opsForValue().set(LOGIN_CODE_KEY + phone, code, LOGIN_CODE_TTL, TimeUnit.MINUTES);
        return Result.ok();
    }

    @Override
    public Result<String> login(LoginFormDTO loginForm) {
        String phone = loginForm.getPhone();
        if (RegexUtils.isPhoneInvalid(phone)) return Result.fail("手机号格式错误");

        String code = loginForm.getCode();
        String password = loginForm.getPassword();
        boolean hasCode = StrUtil.isNotBlank(code);
        boolean hasPassword = StrUtil.isNotBlank(password);
        if (hasCode == hasPassword) {
            return Result.fail("请提供短信验证码或密码，二选一");
        }

        if (hasCode && !consumeCode(phone, code)) {
            return Result.fail("验证码错误或已过期");
        }

        User user = query().eq("phone", phone).one();
        if (hasPassword) {
            if (user == null || !PasswordEncoder.matches(user.getPassword(), password)) {
                return Result.fail("手机号或密码错误");
            }
        } else if (user == null) {
            user = createUserWithPhone(phone, null);
        }

        return session(user);
    }

    // 本机体验入口只签发演示账号的普通会话，默认关闭，不接受外部账号参数。
    @Override
    public Result<String> experience() {
        if (!experienceEnabled) return Result.fail("未启用体验登录");
        User demo = query().eq("id", 20001L).eq("phone", "13800000000").one();
        if (demo == null) return Result.fail("体验账号不存在");
        return session(demo);
    }

    private Result<String> session(User user) {
        if (Boolean.TRUE.equals(user.getBanned())) return Result.fail("账号已被封禁");

        // 沿用校验密码时读到的版本，避免并发重置使旧密码获得新版会话。
        String token = UUID.randomUUID().toString(true);
        stringRedisTemplate.execute(SAVE_SESSION_SCRIPT, Collections.singletonList(LOGIN_USER_KEY + token),
                user.getId().toString(), user.getSessionVersion().toString(),
                String.valueOf(TimeUnit.MINUTES.toSeconds(LOGIN_USER_TTL)));
        return Result.ok(token);
    }

    private boolean consumeCode(String phone, String code) {
        if (code == null || !code.matches("[0-9]{6}")) return false;
        return Long.valueOf(1).equals(stringRedisTemplate.execute(CONSUME_CODE_SCRIPT,
                Collections.singletonList(LOGIN_CODE_KEY + phone), code));
    }

    private static long dayId(LocalDate day) {
        return Long.parseLong(day.format(DateTimeFormatter.BASIC_ISO_DATE));
    }

    @Override
    public Result<UserRewardsVO> rewards() {
        long userId = UserHolder.getUser().getId();
        LocalDate today = LocalDate.now(BEIJING);
        long date = dayId(today);
        List<Integer> types = creditMapper.rewardTypes(userId);
        return Result.ok(new UserRewardsVO(today.toString(), !creditMapper.signDates(userId, date, date).isEmpty(),
                types.contains(LEDGER_REGISTRATION), types.contains(LEDGER_FIRST_IMAGE), types.contains(LEDGER_DEDUCT)));
    }

    @Override
    @Transactional
    public Result<Void> sign() {
        long userId = UserHolder.getUser().getId();
        long today = dayId(LocalDate.now(BEIJING));
        creditMapper.lockAccount(userId);
        if (creditMapper.signDates(userId, today, today).isEmpty()) {
            credits.grantPoints(userId, today, SIGN_POINTS, LEDGER_SIGN);
        }
        return Result.ok();
    }

    @Override
    public Result<Void> logout(String token) {
        if (StrUtil.isBlank(token)) {
            return Result.ok();
        }
        //将当前用户从redis中清除
        String key = LOGIN_USER_KEY + token;
        stringRedisTemplate.delete(key);
        return Result.ok();
    }

    @Override
    public Result<Integer> signCount() {
        long userId = UserHolder.getUser().getId();
        LocalDate today = LocalDate.now(BEIJING);
        int day = today.getDayOfMonth();
        // 兼容升级当月已经写入的旧签到位图。奖励资格只认入账流水。
        String key = USER_SIGN_KEY + userId + today.format(DateTimeFormatter.ofPattern(":yyyyMM"));
        List<Long> bits = stringRedisTemplate.opsForValue().bitField(key, BitFieldSubCommands.create()
                .get(BitFieldSubCommands.BitFieldType.unsigned(day)).valueAt(0));
        long mask = bits == null || bits.isEmpty() || bits.get(0) == null ? 0 : bits.get(0);
        for (long date : creditMapper.signDates(userId, dayId(today.withDayOfMonth(1)), dayId(today))) {
            mask |= 1L << (day - date % 100);
        }
        return Result.ok(Long.numberOfTrailingZeros(~mask));
    }

    private static String passwordError(String password) {
        if (StrUtil.isBlank(password)) return "密码不能为空";
        if (password.length() < 6 || password.length() > 20) return "密码不能太短或太长";
        return null;
    }

    @Override
    public Result<Void> setPassword(LoginFormDTO loginFormDTO) {
        String password = loginFormDTO.getPassword();
        String error = passwordError(password);
        if (error != null) return Result.fail(error);

        boolean updated = update()
                .set("password", PasswordEncoder.encode(password))
                .eq("id", UserHolder.getUser().getId())
                .and(w -> w.isNull("password").or().eq("password", ""))
                .update();
        return updated ? Result.ok() : Result.fail("该账号已设置密码或不存在");
    }

    @Override
    public Result<Void> resetPassword(LoginFormDTO loginFormDTO) {
        String phone = loginFormDTO.getPhone();
        if (RegexUtils.isPhoneInvalid(phone)) return Result.fail("手机号格式错误");
        String password = loginFormDTO.getPassword();
        String error = passwordError(password);
        if (error != null) return Result.fail(error);

        if (!consumeCode(phone, loginFormDTO.getCode())) {
            return Result.fail("手机号或验证码无效");
        }

        boolean updated = update()
                .set("password", PasswordEncoder.encode(password))
                .setSql("session_version = session_version + 1")
                .eq("phone", phone)
                .ne("password", "")
                .update();
        return updated ? Result.ok() : Result.fail("请先登录并设置初始密码");
    }

    @Override
    public Result<Void> saveMe(UserProfileDTO userProfileDTO) {
        String nickName = userProfileDTO.getNickName();
        String icon = userProfileDTO.getIcon();
        String city = userProfileDTO.getCity();
        String cover = userProfileDTO.getCover();
        String introduce = userProfileDTO.getIntroduce();
        Boolean gender = userProfileDTO.getGender();
        LocalDate birthday = userProfileDTO.getBirthday();

        boolean updateUser = nickName != null || icon != null;
        boolean updateInfo = cover != null || city != null || introduce != null || userProfileDTO.isGenderProvided()
                || userProfileDTO.isBirthdayProvided();
        if ((!updateUser && !updateInfo)
                || (nickName != null && StrUtil.isBlank(nickName))
                || exceedsLength(nickName, 32) || (icon != null && !AVATARS.contains(icon))
                || (cover != null && !COVERS.contains(cover))
                || exceedsLength(city, 64) || exceedsLength(introduce, 128)) {
            return Result.fail("请求参数不合法");
        }

        if (birthday != null && (birthday.getYear() < 1000 || birthday.getYear() > 9999)) {
            return Result.fail("请求参数不合法");
        }

        Long userId = UserHolder.getUser().getId();
        Boolean saved = transactionTemplate.execute(status -> {
            // 同一用户首次并发编辑时，先锁住用户行，再判断是否需要新增详情。
            if (getBaseMapper().lockById(userId) == null) {
                return false;
            }

            if (updateUser) {
                update().eq("id", userId)
                        .set(nickName != null, "nick_name", nickName)
                        .set(icon != null, "icon", icon)
                        .update();
            }

            if (nickName != null) getBaseMapper().refreshAuthorPosts(userId);

            if (updateInfo) {
                if (userInfoService.getById(userId) == null) {
                    userInfoService.save(new UserInfo().setUserId(userId).setCity(city).setCover(cover)
                            .setIntroduce(introduce).setGender(gender).setBirthday(birthday));
                } else {
                    userInfoService.update().eq("user_id", userId)
                            .set(city != null, "city", city)
                            .set(cover != null, "cover", cover)
                            .set(introduce != null, "introduce", introduce)
                            .set(userProfileDTO.isGenderProvided(), "gender", gender)
                            .set(userProfileDTO.isBirthdayProvided(), "birthday", birthday)
                            .update();
                }
            }

            return true;
        });
        if (!Boolean.TRUE.equals(saved)) {
            return Result.fail("用户不存在");
        }

        return Result.ok();
    }

    private boolean exceedsLength(String value, int maxLength) {
        return value != null && value.codePointCount(0, value.length()) > maxLength;
    }

    @Override
    @Transactional
    public Result<String> createAccount(LoginFormDTO loginForm) {
        String phone = loginForm.getPhone();
        if (RegexUtils.isPhoneInvalid(phone)) return Result.fail("手机号格式错误");
        String error = passwordError(loginForm.getPassword());
        if (error != null) return Result.fail(error);
        if (query().eq("phone", phone).count() > 0) return Result.fail("该手机号已注册");
        User user = createUserWithPhone(phone, loginForm.getPassword());
        adminLog.record("新建用户", user.getId(), "已按注册规则赠点");
        return Result.ok(user.getId().toString());
    }

    private User createUserWithPhone(String phone, String password) {
        User user = new User();
        if (password != null) user.setPassword(PasswordEncoder.encode(password));
        user.setPhone(phone);
        user.setSessionVersion(0L);
        user.setNickName(USER_NICK_NAME_PREFIX + RandomUtil.randomString(10));
        user.setCreateTime(LocalDateTime.now());
        user.setUpdateTime(LocalDateTime.now());
        return transactionTemplate.execute(status -> {
            if (!save(user)) throw new IllegalStateException("注册失败");
            PublicNumbers.assign(getBaseMapper(), user.getId());
            creditMapper.lockAccount(user.getId());
            credits.grantPoints(user.getId(), user.getId(), REGISTRATION_POINTS, LEDGER_REGISTRATION);
            return user;
        });

    }
}

package com.example.auth.auth;

import com.example.auth.auth.dto.LoginRequest;
import com.example.auth.auth.dto.LoginResponse;
import com.example.auth.auth.dto.RegisterRequest;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;
    private final VerificationTokenRepository tokenRepository;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            BCryptPasswordEncoder passwordEncoder,
            VerificationTokenRepository tokenRepository,
            JwtService jwtService
    ) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.tokenRepository = tokenRepository;
        this.jwtService = jwtService;
    }

    public void register(RegisterRequest request) {

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already registered");
        }

        String hashedPassword = passwordEncoder.encode(request.getPassword());

        // enabled 默认就是 false（你 User 构造器里已经设置了）
        User user = new User(request.getEmail(), hashedPassword);
        userRepository.save(user);

        // 生成验证 token（邮件发 raw，数据库存 hash）
        String rawToken = generateRawToken();
        String tokenHash = sha256Hex(rawToken);

        Instant expiresAt = Instant.now().plus(Duration.ofMinutes(15));
        VerificationToken token = new VerificationToken(user, tokenHash, expiresAt);
        tokenRepository.save(token);

        // 开发阶段先打印链接（之后换成邮件发送）
        String verifyLink = "http://localhost:4200/verify?token=" + rawToken;
        System.out.println("VERIFY LINK: " + verifyLink);
    }

    public void verifyEmail(String rawToken) {
        String tokenHash = sha256Hex(rawToken);

        VerificationToken token = tokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new IllegalArgumentException("Invalid token"));

        if (token.isUsed()) {
            throw new IllegalArgumentException("Token already used");
        }

        if (token.isExpired()) {
            throw new IllegalArgumentException("Token expired");
        }

        User user = token.getUser();
        user.enable();
        userRepository.save(user);

        token.markUsed();
        tokenRepository.save(token);
    }

    // JWT Login（access token）
    public LoginResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail())
                .orElseThrow(() -> new IllegalArgumentException("Invalid credentials"));

        if (!user.isEnabled()) {
            throw new IllegalArgumentException("Please verify your email first");
        }

        boolean ok = passwordEncoder.matches(request.getPassword(), user.getPassword());
        if (!ok) {
            throw new IllegalArgumentException("Invalid credentials");
        }

        String accessToken = jwtService.generateAccessToken(user);
        return new LoginResponse(accessToken, jwtService.getExpiresInSeconds());
    }

    private static String generateRawToken() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}

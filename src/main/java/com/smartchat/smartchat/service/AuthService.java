package com.smartchat.smartchat.service;

import com.smartchat.smartchat.config.AppProperties;
import com.smartchat.smartchat.dto.AuthProvidersResponse;
import com.smartchat.smartchat.dto.AuthResponse;
import com.smartchat.smartchat.dto.LoginRequest;
import com.smartchat.smartchat.dto.RegisterRequest;
import com.smartchat.smartchat.entity.RoomMember;
import com.smartchat.smartchat.entity.User;
import com.smartchat.smartchat.exception.ConflictException;
import com.smartchat.smartchat.exception.UnauthorizedException;
import com.smartchat.smartchat.repository.RoomMemberRepository;
import com.smartchat.smartchat.repository.RoomRepository;
import com.smartchat.smartchat.repository.UserRepository;
import com.smartchat.smartchat.security.JwtTokenProvider;
import com.smartchat.smartchat.security.google.GoogleIdentity;
import com.smartchat.smartchat.security.google.GoogleTokenVerifier;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.random.RandomGenerator;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final RandomGenerator RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RoomRepository roomRepository;
    private final RoomMemberRepository roomMemberRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AuthenticationManager authenticationManager;
    private final GoogleTokenVerifier googleTokenVerifier;
    private final AppProperties appProperties;
    private final Clock clock;

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.getEmail());
        String username = request.getUsername().trim();

        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("Email is already registered.");
        }
        if (userRepository.existsByUsername(username)) {
            throw new ConflictException("Username is already taken.");
        }

        User user = userRepository.save(User.builder()
                .username(username)
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .tier(User.UserTier.FREE)
                .build());

        joinDefaultRoom(user);
        return toAuthResponse(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        String email = normalizeEmail(request.getEmail());

        // Accounts created with Google have no password. Same message as a wrong password.
        Optional<User> existing = userRepository.findByEmail(email);
        if (existing.isPresent() && !existing.get().hasPassword()) {
            throw new BadCredentialsException("Invalid email or password");
        }

        // Throws BadCredentialsException on a wrong email or password -> 401 via GlobalExceptionHandler.
        authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(email, request.getPassword()));

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new BadCredentialsException("Invalid email or password"));
        return toAuthResponse(user);
    }

    /**
     * Signs in with a Google ID token and issues our own JWT, so the rest of the app doesn't care
     * how the user signed in. The first Google sign-in creates the account.
     *
     * <p>An existing password account with the same email is NOT linked automatically. Registering
     * here doesn't prove you own the email, so someone could register victim@gmail.com first; if
     * the victim's Google sign-in then joined that account, the attacker's password would still
     * open it ("pre-account takeover"). Refusing is the safe choice until emails are verified.
     */
    @Transactional
    public AuthResponse loginWithGoogle(String credential) {
        GoogleIdentity identity = googleTokenVerifier.verify(credential);
        if (!identity.emailVerified()) {
            throw new UnauthorizedException("Your Google account's email address isn't verified.");
        }

        Optional<User> linked = userRepository.findByGoogleSubject(identity.subject());
        if (linked.isPresent()) {
            return toAuthResponse(linked.get());
        }

        String email = normalizeEmail(identity.email());
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("An account with this email already exists. Sign in with your email and password.");
        }

        User user = userRepository.save(User.builder()
                .username(uniqueUsername(identity.name(), email))
                .email(email)
                .googleSubject(identity.subject())
                .tier(User.UserTier.FREE)
                .build());
        joinDefaultRoom(user);
        return toAuthResponse(user);
    }

    public AuthProvidersResponse providers() {
        AppProperties.Google google = appProperties.google();
        return new AuthProvidersResponse(google.enabled() ? google.clientId() : null);
    }

    /** New users land in #general so the app isn't empty on first login. */
    private void joinDefaultRoom(User user) {
        Long defaultRoomId = appProperties.defaultRoomId();
        if (defaultRoomId == null) {
            return;
        }
        roomRepository.findById(defaultRoomId).ifPresent(room ->
                roomMemberRepository.save(RoomMember.builder()
                        .room(room)
                        .user(user)
                        .role(RoomMember.MemberRole.MEMBER)
                        .status(RoomMember.MemberStatus.ACTIVE)
                        .build()));
    }

    /** "Surya Dana" -> "surya_dana", or "surya_dana_4821" if that's taken. */
    private String uniqueUsername(String name, String email) {
        String base = baseUsername(name, email);
        if (!userRepository.existsByUsername(base)) {
            return base;
        }
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = base + "_" + (1000 + RANDOM.nextInt(9000));
            if (!userRepository.existsByUsername(candidate)) {
                return candidate;
            }
        }
        throw new ConflictException("Couldn't pick a username. Please try again.");
    }

    /**
     * The Google name (or the email's local part) reduced to lowercase letters, digits, "_", "." and
     * "-". Accents are stripped ("José" -> "jose"); too short falls back to "user".
     */
    static String baseUsername(String name, String email) {
        String source = name != null && !name.isBlank() ? name : email.substring(0, email.indexOf('@'));
        String ascii = Normalizer.normalize(source, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String cleaned = ascii.toLowerCase(Locale.ROOT)
                .trim()
                .replaceAll("\\s+", "_")
                .replaceAll("[^a-z0-9_.-]", "")
                .replaceAll("_{2,}", "_")
                .replaceAll("^[_.-]+|[_.-]+$", "");
        if (cleaned.length() > 30) {
            cleaned = cleaned.substring(0, 30); // leaves room for a "_1234" suffix within the 50-char limit
        }
        return cleaned.length() < 3 ? "user" : cleaned;
    }

    private AuthResponse toAuthResponse(User user) {
        return new AuthResponse(
                jwtTokenProvider.generateToken(user.getEmail()),
                user.getUsername(),
                user.getEmail(),
                user.effectiveTier(LocalDateTime.now(clock)).name());
    }

    /** "Surya@Mail.com " and "surya@mail.com" must be the same account. */
    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}

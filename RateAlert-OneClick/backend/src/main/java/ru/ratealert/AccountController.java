package ru.ratealert;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
class AccountController {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final JdbcTemplate jdbc;

    AccountController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    void register(@RequestBody Credentials credentials) {
        String email = validate(credentials);
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        String encoded = Base64.getEncoder().encodeToString(salt) + ":"
                + Base64.getEncoder().encodeToString(hash(credentials.password(), salt));
        try {
            jdbc.update("INSERT INTO users (email, password_hash) VALUES (?, ?)", email, encoded);
        } catch (DuplicateKeyException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Аккаунт уже существует");
        }
    }

    @PostMapping("/login")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void login(@RequestBody Credentials credentials, HttpServletRequest request) {
        String email = validate(credentials);
        var users = jdbc.query("SELECT id, email, password_hash FROM users WHERE email = ?",
                (rs, row) -> new StoredAccount(new Account(rs.getLong("id"), rs.getString("email")),
                        rs.getString("password_hash")), email);
        if (users.isEmpty() || !matches(credentials.password(), users.getFirst().passwordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Неверный email или пароль");
        }
        var previous = request.getSession(false);
        if (previous != null) {
            previous.invalidate();
        }
        request.getSession(true).setAttribute("account", users.getFirst().account());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    @GetMapping("/me")
    Account current(HttpSession session) {
        return requireAccount(session);
    }

    static Account requireAccount(HttpSession session) {
        if (session.getAttribute("account") instanceof Account account) {
            return account;
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Войдите в аккаунт");
    }

    private static String validate(Credentials input) {
        if (input.email() == null || input.password() == null
                || input.password().length() < 8 || input.password().length() > 128) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Введите email и пароль от 8 до 128 символов");
        }
        String email = input.email().strip().toLowerCase(Locale.ROOT);
        try {
            var address = new InternetAddress(email, true);
            address.validate();
            if (email.length() > 254 || !email.equals(address.getAddress())) {
                throw new AddressException("Expected a single address");
            }
        } catch (AddressException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некорректный email");
        }
        return email;
    }

    private static boolean matches(String password, String encoded) {
        String[] parts = encoded.split(":", 2);
        var base64 = Base64.getDecoder();
        return MessageDigest.isEqual(base64.decode(parts[1]), hash(password, base64.decode(parts[0])));
    }

    private static byte[] hash(String password, byte[] salt) {
        var spec = new PBEKeySpec(password.toCharArray(), salt, 600_000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("PBKDF2 unavailable", failure);
        } finally {
            spec.clearPassword();
        }
    }

    record Credentials(String email, String password) {}
    record Account(long id, String email) {}
    private record StoredAccount(Account account, String passwordHash) {}
}

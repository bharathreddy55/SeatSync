package com.seatsync.userservice.service;

import com.seatsync.userservice.dto.AuthResponse;
import com.seatsync.userservice.dto.LoginRequest;
import com.seatsync.userservice.dto.RegisterRequest;
import com.seatsync.userservice.dto.UserResponse;
import com.seatsync.userservice.model.Role;
import com.seatsync.userservice.model.User;
import com.seatsync.userservice.model.UserActivity;
import com.seatsync.userservice.repository.UserRepository;
import com.seatsync.userservice.repository.UserActivityRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserActivityRepository userActivityRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final UserSessionService sessions;

    public UserService(UserRepository userRepository, UserActivityRepository userActivityRepository,
                       PasswordEncoder passwordEncoder, AuthenticationManager authenticationManager,
                       UserSessionService sessions) {
        this.userRepository = userRepository;
        this.userActivityRepository = userActivityRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.sessions = sessions;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email already in use");
        }

        User user = User.builder()
                .name(request.getName())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .phoneNumber(request.getPhoneNumber())
                .role(Role.USER)
                .build();

        User saved = userRepository.save(user);
        userActivityRepository.save(new UserActivity(saved.getEmail(), "REGISTER"));

        return sessions.start(saved);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        var account = userRepository.lockByEmail(request.getEmail());
        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword())
        );
        User user = account.orElseThrow(() ->
                new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid email or password."));

        userActivityRepository.save(new UserActivity(request.getEmail(), "LOGIN"));

        return sessions.start(user);
    }

    public UserResponse getProfile(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException("User not found"));

        return UserResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .phoneNumber(user.getPhoneNumber())
                .role(user.getRole().name())
                .createdAt(user.getCreatedAt())
                .build();
    }

    public List<UserActivity> getUserActivities(String email) {
        return userActivityRepository.findByEmailOrderByTimestampDesc(email);
    }
}

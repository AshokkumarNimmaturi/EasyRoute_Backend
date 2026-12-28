package com.logistics.platform;

import com.logistics.platform.dto.request.RegisterRequest;
import com.logistics.platform.dto.request.SupportTicketCreateRequest;
import com.logistics.platform.dto.response.AuthResponse;
import com.logistics.platform.dto.response.SupportTicketResponse;
import com.logistics.platform.dto.response.UserProfileResponse;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.SupportTicket;
import com.logistics.platform.entity.SupportTicketStatus;
import com.logistics.platform.entity.User;
import com.logistics.platform.exception.UnauthorizedException;
import com.logistics.platform.repository.SupportTicketRepository;
import com.logistics.platform.repository.TruckRepository;
import com.logistics.platform.repository.UserRepository;
import com.logistics.platform.security.JwtTokenProvider;
import com.logistics.platform.service.AuditLogService;
import com.logistics.platform.service.NotificationService;
import com.logistics.platform.serviceImpl.AuthServiceImpl;
import com.logistics.platform.serviceImpl.SupportTicketServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserCodeAndSupportTicketTests {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtTokenProvider tokenProvider;
    @Mock
    private TruckRepository truckRepository;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private NotificationService notificationService;
    @Mock
    private SupportTicketRepository supportTicketRepository;

    private AuthServiceImpl authService;
    private SupportTicketServiceImpl supportTicketService;

    @BeforeEach
    void setUp() {
        authService = new AuthServiceImpl(
                userRepository, passwordEncoder, authenticationManager,
                tokenProvider, truckRepository, auditLogService, notificationService
        );
        supportTicketService = new SupportTicketServiceImpl(
                supportTicketRepository, userRepository, notificationService
        );
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void registerAssignsUniquePlatformUserCode() {
        RegisterRequest req = new RegisterRequest();
        req.setName("Ravi Driver");
        req.setEmail("ravi@example.com");
        req.setPhone("9876543210");
        req.setPassword("secret123");
        req.setRole(Role.ROLE_DRIVER);

        when(userRepository.existsByEmail("ravi@example.com")).thenReturn(false);
        when(userRepository.existsByPhone("9876543210")).thenReturn(false);
        when(userRepository.existsByUserCode(anyString())).thenReturn(false);
        when(passwordEncoder.encode("secret123")).thenReturn("hashed");
        when(tokenProvider.generateToken("ravi@example.com")).thenReturn("jwt-token");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId(UUID.randomUUID());
            return u;
        });

        AuthResponse resp = authService.register(req);

        assertNotNull(resp.getUserCode());
        assertTrue(resp.getUserCode().startsWith("ER-U"));
    }

    @Test
    void getProfileBackfillsMissingUserCodeForLegacyUser() {
        User legacy = User.builder()
                .name("Legacy Admin")
                .email("admin@example.com")
                .phone("9000000000")
                .password("hashed")
                .role(Role.ROLE_ADMIN)
                .build();
        legacy.setId(UUID.randomUUID());

        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(legacy));
        when(userRepository.existsByUserCode(anyString())).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        UserProfileResponse profile = authService.getProfile("admin@example.com");

        assertNotNull(profile.getUserCode());
        assertTrue(profile.getUserCode().startsWith("ER-U"));
    }

    @Test
    void supportTicketIncludesUserCodeAndAllowsAdminOrOwnerView() {
        User owner = User.builder()
                .name("Customer One")
                .email("cust1@example.com")
                .phone("9111111111")
                .role(Role.ROLE_CUSTOMER)
                .userCode("ER-U1234567")
                .build();
        owner.setId(UUID.randomUUID());

        User admin = User.builder()
                .name("Admin")
                .email("admin@example.com")
                .role(Role.ROLE_ADMIN)
                .userCode("ER-U0000001")
                .build();
        admin.setId(UUID.randomUUID());

        User other = User.builder()
                .name("Other")
                .email("other@example.com")
                .role(Role.ROLE_CUSTOMER)
                .userCode("ER-U9999999")
                .build();
        other.setId(UUID.randomUUID());

        UUID ticketId = UUID.randomUUID();
        SupportTicket savedTicket = SupportTicket.builder()
                .raisedBy(owner)
                .subject("Delay on parcel")
                .description("Full ticket description")
                .category("SHIPMENT")
                .status(SupportTicketStatus.OPEN)
                .build();
        savedTicket.setId(ticketId);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("cust1@example.com", null)
        );
        when(userRepository.findByEmail("cust1@example.com")).thenReturn(Optional.of(owner));
        when(supportTicketRepository.save(any(SupportTicket.class))).thenReturn(savedTicket);

        SupportTicketCreateRequest createReq = new SupportTicketCreateRequest();
        createReq.setSubject("Delay on parcel");
        createReq.setDescription("Full ticket description");
        createReq.setCategory("SHIPMENT");

        SupportTicketResponse created = supportTicketService.createTicket(createReq);
        assertEquals("ER-U1234567", created.getRaisedByUserCode());
        assertEquals("9111111111", created.getRaisedByPhone());

        when(supportTicketRepository.findById(ticketId)).thenReturn(Optional.of(savedTicket));

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin@example.com", null)
        );
        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));
        SupportTicketResponse adminView = supportTicketService.getTicketById(ticketId);
        assertEquals("ER-U1234567", adminView.getRaisedByUserCode());
        assertEquals("Full ticket description", adminView.getDescription());

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("other@example.com", null)
        );
        when(userRepository.findByEmail("other@example.com")).thenReturn(Optional.of(other));
        assertThrows(UnauthorizedException.class, () -> supportTicketService.getTicketById(ticketId));
    }
}

package com.logistics.platform.serviceImpl;

import com.logistics.platform.service.NotificationService;
import com.logistics.platform.service.SupportTicketService;

import com.logistics.platform.dto.request.SupportTicketCreateRequest;
import com.logistics.platform.dto.request.SupportTicketReplyRequest;
import com.logistics.platform.dto.response.SupportTicketResponse;
import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.SupportTicket;
import com.logistics.platform.entity.SupportTicketStatus;
import com.logistics.platform.entity.User;
import com.logistics.platform.exception.ResourceNotFoundException;
import com.logistics.platform.exception.UnauthorizedException;
import com.logistics.platform.repository.SupportTicketRepository;
import com.logistics.platform.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SupportTicketServiceImpl implements SupportTicketService {

    private final SupportTicketRepository supportTicketRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    private User getCurrentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String email = auth.getName();
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    @Transactional
    public SupportTicketResponse createTicket(SupportTicketCreateRequest request) {
        User currentUser = getCurrentUser();
        if (currentUser.getUserCode() == null || currentUser.getUserCode().isBlank()) {
            String code;
            do {
                code = User.generateUserCode();
            } while (userRepository.existsByUserCode(code));
            currentUser.setUserCode(code);
            currentUser = userRepository.save(currentUser);
        }

        SupportTicket ticket = SupportTicket.builder()
                .raisedBy(currentUser)
                .subject(request.getSubject())
                .description(request.getDescription())
                .category(request.getCategory() != null ? request.getCategory() : "OTHER")
                .status(SupportTicketStatus.OPEN)
                .build();

        SupportTicket saved = supportTicketRepository.save(ticket);

        notificationService.sendEmail(
                currentUser.getEmail(),
                "Support Ticket Received: " + saved.getSubject(),
                "Hello " + currentUser.getName() + " (" + currentUser.getUserCode() + "),\n\n"
                        + "We have received your support ticket (#" + saved.getId() + ").\n"
                        + "User ID: " + currentUser.getUserCode() + "\n"
                        + "Category: " + saved.getCategory() + "\n"
                        + "Status: " + saved.getStatus() + "\n\n"
                        + "Our support team will review and respond shortly.\n\n"
                        + "Best regards,\nEasyRoute Support"
        );

        return SupportTicketResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<SupportTicketResponse> getMyTickets() {
        User currentUser = getCurrentUser();
        return supportTicketRepository.findByRaisedBy_IdOrderByCreatedAtDesc(currentUser.getId())
                .stream()
                .map(SupportTicketResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<SupportTicketResponse> getAllTickets() {
        return supportTicketRepository.findAllByOrderByCreatedAtDesc()
                .stream()
                .map(SupportTicketResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public SupportTicketResponse getTicketById(UUID ticketId) {
        User currentUser = getCurrentUser();
        SupportTicket ticket = supportTicketRepository.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket not found with id: " + ticketId));

        boolean isAdmin = currentUser.getRole() == Role.ROLE_ADMIN;
        boolean isOwner = ticket.getRaisedBy() != null && ticket.getRaisedBy().getId().equals(currentUser.getId());
        if (!isAdmin && !isOwner) {
            throw new UnauthorizedException("You are not authorized to view this support ticket");
        }
        return SupportTicketResponse.from(ticket);
    }

    @Transactional
    public SupportTicketResponse replyToTicket(UUID ticketId, SupportTicketReplyRequest request) {
        SupportTicket ticket = supportTicketRepository.findById(ticketId)
                .orElseThrow(() -> new ResourceNotFoundException("Ticket not found with id: " + ticketId));

        if (request.getAdminReply() != null) {
            ticket.setAdminReply(request.getAdminReply());
        }
        if (request.getStatus() != null) {
            ticket.setStatus(SupportTicketStatus.valueOf(request.getStatus()));
        }

        SupportTicket updated = supportTicketRepository.save(ticket);

        if (updated.getRaisedBy() != null && updated.getRaisedBy().getEmail() != null) {
            StringBuilder body = new StringBuilder();
            body.append("Hello ").append(updated.getRaisedBy().getName()).append(",\n\n");
            body.append("There is an update on your support ticket: ").append(updated.getSubject()).append("\n");
            body.append("Status: ").append(updated.getStatus()).append("\n");
            if (updated.getAdminReply() != null && !updated.getAdminReply().isBlank()) {
                body.append("Admin Reply: ").append(updated.getAdminReply()).append("\n");
            }
            body.append("\nBest regards,\nEasyRoute Support");

            notificationService.sendEmail(
                    updated.getRaisedBy().getEmail(),
                    "Support Ticket Update: " + updated.getSubject(),
                    body.toString()
            );
        }

        return SupportTicketResponse.from(updated);
    }
}

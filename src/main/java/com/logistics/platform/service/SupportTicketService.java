package com.logistics.platform.service;

import com.logistics.platform.dto.request.SupportTicketCreateRequest;
import com.logistics.platform.dto.request.SupportTicketReplyRequest;
import com.logistics.platform.dto.response.SupportTicketResponse;

import java.util.List;
import java.util.UUID;

public interface SupportTicketService {

    SupportTicketResponse createTicket(SupportTicketCreateRequest request);

    List<SupportTicketResponse> getMyTickets();

    List<SupportTicketResponse> getAllTickets();

    SupportTicketResponse getTicketById(UUID ticketId);

    SupportTicketResponse replyToTicket(UUID ticketId, SupportTicketReplyRequest request);
}

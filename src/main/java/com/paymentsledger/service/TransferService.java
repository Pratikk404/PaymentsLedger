package com.paymentsledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentsledger.api.dto.CreateTransferRequest;
import com.paymentsledger.api.dto.TransferResponse;
import com.paymentsledger.exception.ApiException;
import com.paymentsledger.repository.EntryRepository;
import com.paymentsledger.repository.TransferRepository;
import com.paymentsledger.repository.TransferRow;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TransferService {

    private final TransferWriter writer;
    private final TransferRepository transfers;
    private final EntryRepository entries;
    private final IdempotencyExecutor idempotency;
    private final ObjectMapper mapper;

    public TransferService(
            TransferWriter writer,
            TransferRepository transfers,
            EntryRepository entries,
            IdempotencyExecutor idempotency,
            ObjectMapper mapper) {
        this.writer = writer;
        this.transfers = transfers;
        this.entries = entries;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    @Transactional
    public IdempotentResult createTransfer(String rawKey, CreateTransferRequest request) {
        return idempotency.execute(
                rawKey,
                "POST /api/transfers",
                "/api/transfers",
                request,
                201,
                () -> {
                    TransferResponse response = writer.executeDirect(
                            request.sourceAccountId(),
                            request.destinationAccountId(),
                            request.amountMinor(),
                            request.currency());
                    return mapper.valueToTree(response);
                });
    }

    @Transactional
    public IdempotentResult reverseTransfer(String rawKey, long transferId) {
        return idempotency.execute(
                rawKey,
                "POST /api/transfers/{id}/reverse",
                "/api/transfers/" + transferId + "/reverse",
                null,
                201,
                () -> {
                    TransferResponse response = writer.executeReversal(transferId);
                    return mapper.valueToTree(response);
                });
    }

    @Transactional(readOnly = true)
    public TransferResponse getTransfer(long id) {
        TransferRow row = transfers.findById(id)
                .orElseThrow(() -> ApiException.notFound("Transfer not found: " + id));
        return new TransferResponse(
                row.id(),
                row.paymentIntentId(),
                row.reversesTransferId(),
                row.currency(),
                row.createdAt(),
                entries.findByTransferId(id));
    }
}

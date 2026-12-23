package com.paymentsledger.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.paymentsledger.api.dto.EntryResponse;
import com.paymentsledger.api.dto.TransferResponse;
import com.paymentsledger.exception.ApiException;
import com.paymentsledger.repository.AccountRepository;
import com.paymentsledger.repository.AccountRow;
import com.paymentsledger.repository.EntryRepository;
import com.paymentsledger.repository.PaymentIntentRepository;
import com.paymentsledger.repository.PaymentIntentRow;
import com.paymentsledger.repository.TransferRepository;
import com.paymentsledger.repository.TransferRow;

import org.springframework.stereotype.Component;

/**
 * Contains the actual ledger writes. It is not transactional by itself; callers
 * open the transaction. Every path locks rows in a fixed order:
 * intent row (if any), transfer row (for reversals), then account rows by id.
 */
@Component
public class TransferWriter {

    private final AccountRepository accounts;
    private final TransferRepository transfers;
    private final EntryRepository entries;
    private final PaymentIntentRepository intents;

    public TransferWriter(
            AccountRepository accounts,
            TransferRepository transfers,
            EntryRepository entries,
            PaymentIntentRepository intents) {
        this.accounts = accounts;
        this.transfers = transfers;
        this.entries = entries;
        this.intents = intents;
    }

    public TransferResponse executeDirect(long sourceAccountId, long destinationAccountId, long amountMinor, String currency) {
        AccountRow source = accounts.findById(sourceAccountId)
                .orElseThrow(() -> ApiException.notFound("Account not found: " + sourceAccountId));
        if (!source.allowOverdraft()) {
            throw ApiException.unprocessable(
                    "Direct transfer not allowed",
                    "Direct transfers require a source account with allowOverdraft=true. Use a payment intent for account "
                            + sourceAccountId + ".");
        }
        return doTransfer(sourceAccountId, destinationAccountId, amountMinor, currency, null, null);
    }

    public TransferResponse executeIntent(long intentId) {
        PaymentIntentRow intent = intents.findByIdForUpdate(intentId)
                .orElseThrow(() -> ApiException.notFound("Payment intent not found: " + intentId));

        if ("EXECUTED".equals(intent.status())) {
            throw ApiException.conflict(
                    "Payment intent already executed",
                    "Payment intent " + intentId + " was already executed.");
        }
        if (!"APPROVED".equals(intent.status())) {
            throw ApiException.conflict(
                    "Payment intent is not approved",
                    "Payment intent " + intentId + " must be APPROVED before execution. Current status: "
                            + intent.status());
        }

        int updated = intents.markExecuted(intent.id());
        if (updated != 1) {
            throw ApiException.conflict(
                    "Payment intent already executed",
                    "Payment intent " + intentId + " could not be executed because its status changed.");
        }

        return doTransfer(
                intent.sourceAccountId(),
                intent.destinationAccountId(),
                intent.amountMinor(),
                intent.currency(),
                intent.id(),
                null);
    }

    public TransferResponse executeReversal(long originalTransferId) {
        TransferRow original = transfers.findByIdForUpdate(originalTransferId)
                .orElseThrow(() -> ApiException.notFound("Transfer not found: " + originalTransferId));

        if (original.reversesTransferId() != null) {
            throw ApiException.conflict(
                    "Transfer cannot be reversed",
                    "Transfer " + originalTransferId + " is itself a reversal and cannot be reversed.");
        }

        if (transfers.existsReversalOf(originalTransferId)) {
            throw ApiException.conflict(
                    "Transfer already reversed",
                    "Transfer " + originalTransferId + " was already reversed.");
        }

        List<EntryResponse> originalEntries = entries.findByTransferId(originalTransferId);
        List<EntryResponse> debits = originalEntries.stream().filter(e -> "DEBIT".equals(e.direction())).toList();
        List<EntryResponse> credits = originalEntries.stream().filter(e -> "CREDIT".equals(e.direction())).toList();
        if (originalEntries.size() != 2 || debits.size() != 1 || credits.size() != 1) {
            throw new IllegalStateException("Transfer " + originalTransferId + " does not have exactly two entries");
        }

        EntryResponse debit = debits.get(0);
        EntryResponse credit = credits.get(0);
        // Reverse the flow: the old destination pays the old source.
        return doTransfer(
                credit.accountId(),
                debit.accountId(),
                debit.amountMinor(),
                original.currency(),
                null,
                originalTransferId);
    }

    private TransferResponse doTransfer(
            long sourceAccountId,
            long destinationAccountId,
            long amountMinor,
            String currency,
            Long paymentIntentId,
            Long reversesTransferId) {

        if (sourceAccountId == destinationAccountId) {
            throw ApiException.unprocessable(
                    "Invalid transfer",
                    "Source and destination accounts must differ.");
        }
        if (amountMinor <= 0) {
            throw ApiException.badRequest("amountMinor must be positive.");
        }

        List<Long> sortedIds = new ArrayList<>(List.of(sourceAccountId, destinationAccountId));
        sortedIds.sort(Long::compareTo);
        Map<Long, AccountRow> locked = new HashMap<>();
        for (Long id : sortedIds) {
            AccountRow row = accounts.findByIdForUpdate(id)
                    .orElseThrow(() -> ApiException.notFound("Account not found: " + id));
            locked.put(id, row);
        }
        AccountRow source = locked.get(sourceAccountId);
        AccountRow destination = locked.get(destinationAccountId);

        if (!source.currency().equals(currency) || !destination.currency().equals(currency)) {
            throw ApiException.unprocessable(
                    "Currency mismatch",
                    "Transfer currency must match both account currencies.");
        }

        if (!source.allowOverdraft()) {
            long balance = accounts.balance(sourceAccountId);
            if (balance < amountMinor) {
                throw ApiException.unprocessable(
                        "Insufficient funds",
                        "Account " + sourceAccountId + " has " + balance + " minor units and cannot send "
                                + amountMinor + ".");
            }
        }

        TransferRow transfer = transfers.insert(paymentIntentId, reversesTransferId, currency);
        EntryResponse debit = entries.insert(transfer.id(), sourceAccountId, currency, "DEBIT", amountMinor);
        EntryResponse credit = entries.insert(transfer.id(), destinationAccountId, currency, "CREDIT", amountMinor);

        return new TransferResponse(
                transfer.id(),
                transfer.paymentIntentId(),
                transfer.reversesTransferId(),
                transfer.currency(),
                transfer.createdAt(),
                List.of(debit, credit));
    }
}

    /** Structured read-only facts for UI alerts; receipt reason text is deliberately excluded. */
    public record NotificationCommand(String id, int card, String bill, String status, boolean reconciled) { }
    public boolean snapshotOnline() { return online; }
    public List<NotificationCommand> notificationCommands() {
        List<NotificationCommand> result = new ArrayList<>();
        Set<String> local = new HashSet<>();
        for (Pending p : commands.values()) {
            local.add(p.id.toString());
            result.add(new NotificationCommand(p.id.toString(), p.card, p.feedbackBill,
                    p.failure.isEmpty() ? p.status() : "UNKNOWN", p.reconciled));
        }
        for (DockCard c : cards) {
            if (c.activeCapId() == null || local.contains(c.activeCapId().toString())) continue;
            JsonNode receipt = observedReceipts.get(c.activeCapId());
            if (receipt != null) result.add(new NotificationCommand(c.activeCapId().toString(),
                    c.cardId(), c.billId(), receipt.path("status").asText(), false));
        }
        return List.copyOf(result);
    }
    public boolean unresolved() {
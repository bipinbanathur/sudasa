package com.base13.sudasa.core.ai;

import java.io.IOException;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import com.base13.sudasa.core.Database;
import com.base13.sudasa.core.Settings;
import com.base13.sudasa.core.Settings.AiChoice;

/** The only way out to a model. Uses the user's choice, keeps the monthly limit and records what was used. */
public final class AiService {

    public record Usage(int questions, long inputTokens, long outputTokens, double cost, boolean unknownPrices) { }

    private final Database db;
    private final Settings settings;
    private final Secrets secrets;
    private final String claudeAddress;
    private final String openAiAddress;

    public AiService(Database db, Settings settings, Secrets secrets) { this(db, settings, secrets, null, "https://api.openai.com/v1"); }

    AiService(Database db, Settings settings, Secrets secrets, String claudeAddress, String openAiAddress) {
        this.db = db;
        this.settings = settings;
        this.secrets = secrets;
        this.claudeAddress = claudeAddress;
        this.openAiAddress = openAiAddress;
    }

    public Secrets secrets() { return secrets; }

    /** What to fix before a question can be asked, or null when everything is ready. */
    public String missing() throws SQLException {
        AiChoice choice = settings.aiChoice();
        return switch (choice) {
            case OFF -> "AI is off. Turn it on in Settings, under AI.";
            case LOCAL -> settings.aiModel(choice).isEmpty() ? "Enter the model's name in Settings, under AI." : null;
            case CLAUDE, OPENAI -> secrets.has(secretName(choice)) ? null : "Enter your " + choice + " key in Settings, under AI.";
        };
    }

    /** Such as "about 2,300 tokens, $0.01 plus the answer". */
    public String estimate(AiRequest request) throws SQLException {
        long tokens = request.roughTokens();
        AiChoice choice = settings.aiChoice();
        String size = String.format(Locale.ENGLISH, "about %,d tokens", tokens);
        if (choice == AiChoice.LOCAL || choice == AiChoice.OFF) return size;
        OptionalDouble cost = Prices.cost(settings.aiModel(choice), tokens, 0);
        return cost.isEmpty() ? size + ", price not known" : size + String.format(Locale.ENGLISH, ", $%.3f plus the answer", cost.getAsDouble());
    }

    public AiReply ask(AiRequest request, Consumer<String> piece, BooleanSupplier cancelled) throws IOException, SQLException {
        String missing = missing();
        if (missing != null) throw new AiException(missing);
        AiChoice choice = settings.aiChoice();
        String model = settings.aiModel(choice);
        if (choice != AiChoice.LOCAL) {
            double limit = settings.monthlyLimit();
            double next = Prices.cost(model, request.roughTokens(), 0).orElse(0);
            if (thisMonth().cost() + next >= limit) {
                throw new AiException(String.format(Locale.ENGLISH, "This would pass your monthly limit of $%.2f. You can change it in Settings, under AI.", limit));
            }
        }
        AiProvider provider = switch (choice) {
            case CLAUDE -> new ClaudeProvider(key(choice), claudeAddress);
            case OPENAI -> new ChatProvider("OpenAI", openAiAddress, key(choice));
            case LOCAL -> new ChatProvider("The model", settings.localAddress(), null);
            case OFF -> throw new IllegalStateException();
        };
        StringBuilder received = new StringBuilder();
        try {
            AiReply reply = provider.ask(request, model, p -> {
                received.append(p);
                piece.accept(p);
            }, cancelled);
            record(choice, reply.model(), reply.inputTokens(), reply.outputTokens());
            return reply;
        } catch (IOException e) {
            // A stopped or broken answer is still billed, so count what is known to have been used.
            if (!received.isEmpty()) record(choice, model, request.roughTokens(), received.length() / 3);
            throw e;
        }
    }

    private String key(AiChoice choice) throws IOException {
        return secrets.read(secretName(choice)).orElseThrow(() -> new AiException("Enter your " + choice + " key in Settings, under AI."));
    }

    public static String secretName(AiChoice choice) { return choice.name().toLowerCase(Locale.ROOT); }

    private void record(AiChoice choice, String model, long input, long output) throws SQLException {
        OptionalDouble cost = choice == AiChoice.LOCAL ? OptionalDouble.of(0) : Prices.cost(model, input, output);
        db.update("INSERT INTO ai_usage(at, provider, model, input_tokens, output_tokens, cost) VALUES (?,?,?,?,?,?)",
                System.currentTimeMillis(), choice.name(), model, input, output, cost.isPresent() ? cost.getAsDouble() : null);
    }

    public Usage thisMonth() throws SQLException {
        long from = LocalDate.now().withDayOfMonth(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return db.query("SELECT COUNT(*), COALESCE(SUM(input_tokens),0), COALESCE(SUM(output_tokens),0), COALESCE(SUM(cost),0), "
                + "COALESCE(SUM(cost IS NULL),0) FROM ai_usage WHERE at >= ?",
                r -> new Usage(r.getInt(1), r.getLong(2), r.getLong(3), r.getDouble(4), r.getInt(5) > 0), from).getFirst();
    }
}

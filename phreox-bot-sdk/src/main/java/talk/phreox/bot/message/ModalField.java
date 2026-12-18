package talk.phreox.bot.message;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One configurable input field or display block inside an interactive bot {@link Modal}.
 * Supports text, paragraph, number, slider, string select, role/user/channel/mentionable entity selects,
 * toggle/checkbox booleans, hex color pickers, date/datetime pickers, dividers, and info banners.
 */
public final class ModalField {

    public enum Type {

        TEXT("text"),
        PARAGRAPH("paragraph"),
        NUMBER("number"),
        SLIDER("slider"),
        SELECT("select"),
        ROLE_SELECT("role_select"),
        USER_SELECT("user_select"),
        CHANNEL_SELECT("channel_select"),
        MENTIONABLE_SELECT("mentionable_select"),
        TOGGLE("toggle"),
        CHECKBOX("checkbox"),
        COLOR("color"),
        DATE("date"),
        DATETIME("datetime"),
        DIVIDER("divider"),
        INFO("info");

        private final String wire;

        Type(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }
    }

    private final String id;
    private final Type type;
    private final String label;
    private final String description;
    private final String placeholder;
    private final boolean required;
    private final Object defaultValue;
    private final List<String> defaultValues;
    private final Integer minLength;
    private final Integer maxLength;
    private final Double min;
    private final Double max;
    private final Double step;
    private final boolean integer;
    private final String unit;
    private final Integer rows;
    private final Integer minValues;
    private final Integer maxValues;
    private final List<ChannelType> channelTypes;
    private final Boolean excludeEveryone;
    private final List<SelectOption> options;
    private final List<String> presets;
    private final String tone;
    private final String icon;

    private ModalField(Builder builder) {
        this.id = builder.id;
        this.type = builder.type;
        this.label = builder.label;
        this.description = builder.description;
        this.placeholder = builder.placeholder;
        this.required = builder.required;
        this.defaultValue = builder.defaultValue;
        this.defaultValues = List.copyOf(builder.defaultValues);
        this.minLength = builder.minLength;
        this.maxLength = builder.maxLength;
        this.min = builder.min;
        this.max = builder.max;
        this.step = builder.step;
        this.integer = builder.integer;
        this.unit = builder.unit;
        this.rows = builder.rows;
        this.minValues = builder.minValues;
        this.maxValues = builder.maxValues;
        this.channelTypes = List.copyOf(builder.channelTypes);
        this.excludeEveryone = builder.excludeEveryone;
        this.options = List.copyOf(builder.options);
        this.presets = List.copyOf(builder.presets);
        this.tone = builder.tone;
        this.icon = builder.icon;
    }

    public String id() {
        return id;
    }

    public Type type() {
        return type;
    }

    public String label() {
        return label;
    }

    public static Builder text(String id, String label) {
        return new Builder(id, Type.TEXT, label);
    }

    public static Builder paragraph(String id, String label) {
        return new Builder(id, Type.PARAGRAPH, label);
    }

    public static Builder number(String id, String label) {
        return new Builder(id, Type.NUMBER, label);
    }

    public static Builder slider(String id, String label, double min, double max) {
        return new Builder(id, Type.SLIDER, label).min(min).max(max);
    }

    public static Builder select(String id, String label) {
        return new Builder(id, Type.SELECT, label);
    }

    public static Builder roleSelect(String id, String label) {
        return new Builder(id, Type.ROLE_SELECT, label);
    }

    public static Builder userSelect(String id, String label) {
        return new Builder(id, Type.USER_SELECT, label);
    }

    public static Builder channelSelect(String id, String label) {
        return new Builder(id, Type.CHANNEL_SELECT, label);
    }

    public static Builder mentionableSelect(String id, String label) {
        return new Builder(id, Type.MENTIONABLE_SELECT, label);
    }

    public static Builder toggle(String id, String label) {
        return new Builder(id, Type.TOGGLE, label);
    }

    public static Builder checkbox(String id, String label) {
        return new Builder(id, Type.CHECKBOX, label);
    }

    public static Builder color(String id, String label) {
        return new Builder(id, Type.COLOR, label);
    }

    public static Builder date(String id, String label) {
        return new Builder(id, Type.DATE, label);
    }

    public static Builder datetime(String id, String label) {
        return new Builder(id, Type.DATETIME, label);
    }

    public static ModalField divider(String label) {
        return new Builder("divider", Type.DIVIDER, label == null ? "" : label).build();
    }

    public static Builder info(String label, String description) {
        return new Builder("info", Type.INFO, label).description(description);
    }

    public ObjectNode toJson(ObjectMapper mapper) {
        var node = mapper.createObjectNode();

        node.put("id", id);
        node.put("type", type.wire());
        node.put("label", label);

        if (description != null && !description.isBlank()) {
            node.put("description", description);
        }
        if (placeholder != null && !placeholder.isBlank()) {
            node.put("placeholder", placeholder);
        }
        if (required) {
            node.put("required", true);
        }
        if (defaultValue != null) {
            if (defaultValue instanceof Boolean boolVal) {
                node.put("defaultValue", boolVal);
            } else if (defaultValue instanceof Integer intVal) {
                node.put("defaultValue", intVal);
            } else if (defaultValue instanceof Long longVal) {
                node.put("defaultValue", longVal);
            } else if (defaultValue instanceof Double doubleVal) {
                node.put("defaultValue", doubleVal);
            } else {
                node.put("defaultValue", String.valueOf(defaultValue));
            }
        }
        if (!defaultValues.isEmpty()) {
            var arr = node.putArray("defaultValues");
            defaultValues.forEach(arr::add);
        }
        if (minLength != null) {
            node.put("minLength", minLength);
        }
        if (maxLength != null) {
            node.put("maxLength", maxLength);
        }
        if (min != null) {
            node.put("min", min);
        }
        if (max != null) {
            node.put("max", max);
        }
        if (step != null) {
            node.put("step", step);
        }
        if (integer) {
            node.put("integer", true);
        }
        if (unit != null && !unit.isBlank()) {
            node.put("unit", unit);
        }
        if (rows != null) {
            node.put("rows", rows);
        }
        if (minValues != null) {
            node.put("minValues", minValues);
        }
        if (maxValues != null) {
            node.put("maxValues", maxValues);
        }
        if (!channelTypes.isEmpty()) {
            var arr = node.putArray("channelTypes");
            channelTypes.forEach(ct -> arr.add(ct.wire()));
        }
        if (excludeEveryone != null) {
            node.put("excludeEveryone", excludeEveryone);
        }
        if (!options.isEmpty()) {
            var arr = node.putArray("options");
            options.forEach(opt -> arr.add(opt.toJson(mapper)));
        }
        if (!presets.isEmpty()) {
            var arr = node.putArray("presets");
            presets.forEach(arr::add);
        }
        if (tone != null && !tone.isBlank()) {
            node.put("tone", tone);
        }
        if (icon != null && !icon.isBlank()) {
            node.put("icon", icon);
        }

        return node;
    }

    public static final class Builder {

        private final String id;
        private final Type type;
        private final String label;
        private String description;
        private String placeholder;
        private boolean required;
        private Object defaultValue;
        private final List<String> defaultValues = new ArrayList<>();
        private Integer minLength;
        private Integer maxLength;
        private Double min;
        private Double max;
        private Double step;
        private boolean integer;
        private String unit;
        private Integer rows;
        private Integer minValues;
        private Integer maxValues;
        private final List<ChannelType> channelTypes = new ArrayList<>();
        private Boolean excludeEveryone;
        private final List<SelectOption> options = new ArrayList<>();
        private final List<String> presets = new ArrayList<>();
        private String tone;
        private String icon;

        private Builder(String id, Type type, String label) {
            if (id == null || id.isBlank()) {
                throw new IllegalArgumentException("ModalField id must not be blank");
            }
            this.id = id.strip();
            this.type = type;
            this.label = label == null ? "" : label;
        }

        public Builder description(String description) {
            this.description = description;
            return this;
        }

        public Builder placeholder(String placeholder) {
            this.placeholder = placeholder;
            return this;
        }

        public Builder required(boolean required) {
            this.required = required;
            return this;
        }

        public Builder required() {
            return required(true);
        }

        public Builder defaultValue(Object value) {
            this.defaultValue = value;
            return this;
        }

        public Builder defaultValues(String... values) {
            if (values != null) {
                this.defaultValues.addAll(Arrays.asList(values));
            }
            return this;
        }

        public Builder minLength(int minLength) {
            this.minLength = minLength;
            return this;
        }

        public Builder maxLength(int maxLength) {
            this.maxLength = maxLength;
            return this;
        }

        public Builder min(double min) {
            this.min = min;
            return this;
        }

        public Builder max(double max) {
            this.max = max;
            return this;
        }

        public Builder step(double step) {
            this.step = step;
            return this;
        }

        public Builder integer(boolean integer) {
            this.integer = integer;
            return this;
        }

        public Builder unit(String unit) {
            this.unit = unit;
            return this;
        }

        public Builder rows(int rows) {
            this.rows = rows;
            return this;
        }

        public Builder minValues(int minValues) {
            this.minValues = minValues;
            return this;
        }

        public Builder maxValues(int maxValues) {
            this.maxValues = maxValues;
            return this;
        }

        public Builder channelTypes(ChannelType... types) {
            if (types != null) {
                this.channelTypes.addAll(Arrays.asList(types));
            }
            return this;
        }

        public Builder excludeEveryone(boolean excludeEveryone) {
            this.excludeEveryone = excludeEveryone;
            return this;
        }

        public Builder option(SelectOption option) {
            if (option != null) {
                this.options.add(option);
            }
            return this;
        }

        public Builder option(String label, String value) {
            return option(SelectOption.of(label, value));
        }

        public Builder option(String label, String value, String description) {
            return option(SelectOption.of(label, value, description));
        }

        public Builder presets(String... hexColors) {
            if (hexColors != null) {
                this.presets.addAll(Arrays.asList(hexColors));
            }
            return this;
        }

        public Builder tone(String tone) {
            this.tone = tone;
            return this;
        }

        public Builder icon(String icon) {
            this.icon = icon;
            return this;
        }

        public ModalField build() {
            return new ModalField(this);
        }
    }
}

package talk.phreox.bot.automation;

import talk.phreox.bot.client.PhreoxRestClient;
import talk.phreox.bot.event.EventBus;
import talk.phreox.bot.event.MemberJoinEvent;
import talk.phreox.bot.event.MemberLeaveEvent;
import talk.phreox.bot.event.SpaceUpdateEvent;
import talk.phreox.bot.event.VoltEvent;
import tools.jackson.databind.JsonNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TTL and event-invalidated cache of Phreox space metadata (channels, roles, members, and permissions).
 */
public final class SpaceCache {

    public record ChannelInfo(String id, String name, String type, String categoryId) {
    }

    public record RoleInfo(String id, String name, String color, Set<String> permissions) {

        public RoleInfo {
            permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
        }
    }

    public record SpaceSnapshot(
            String id,
            String name,
            String ownerId,
            int volt,
            int level,
            List<ChannelInfo> channels,
            List<RoleInfo> roles,
            List<String> memberIds,
            Map<String, List<String>> memberRoles,
            Instant fetchedAt,
            JsonNode raw
    ) {

        public Optional<RoleInfo> findRoleByNameOrId(String query) {
            if (query == null || query.isBlank()) {
                return Optional.empty();
            }
            var target = query.strip();
            for (var role : roles) {
                if (role.id().equals(target) || role.name().equalsIgnoreCase(target)) {
                    return Optional.of(role);
                }
            }
            return Optional.empty();
        }

        public Optional<ChannelInfo> findChannelByNameOrId(String query) {
            if (query == null || query.isBlank()) {
                return Optional.empty();
            }
            var target = query.strip();
            for (var channel : channels) {
                if (channel.id().equals(target) || channel.name().equalsIgnoreCase(target)) {
                    return Optional.of(channel);
                }
            }
            return Optional.empty();
        }
    }

    private static final Duration DEFAULT_TTL = Duration.ofMinutes(2);

    private final PhreoxRestClient rest;
    private final Duration ttl;
    private final Clock clock;
    private final Map<String, SpaceSnapshot> cache = new ConcurrentHashMap<>();

    public SpaceCache(PhreoxRestClient rest) {
        this(rest, DEFAULT_TTL, Clock.systemUTC());
    }

    public SpaceCache(PhreoxRestClient rest, Duration ttl, Clock clock) {
        this.rest = rest;
        this.ttl = ttl == null || ttl.isNegative() ? DEFAULT_TTL : ttl;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public void attach(EventBus bus) {
        bus.on(SpaceUpdateEvent.class, event -> invalidate(event.spaceId()));
        bus.on(MemberJoinEvent.class, event -> invalidate(event.spaceId()));
        bus.on(MemberLeaveEvent.class, event -> invalidate(event.spaceId()));
        bus.on(VoltEvent.class, event -> invalidate(event.spaceId()));
    }

    public SpaceSnapshot space(String spaceId) {
        if (spaceId == null || spaceId.isBlank()) {
            throw new IllegalArgumentException("spaceId must not be blank");
        }

        var now = clock.instant();
        var cached = cache.get(spaceId);
        if (cached != null && now.isBefore(cached.fetchedAt().plus(ttl))) {
            return cached;
        }

        var fresh = parseSnapshot(rest.getSpace(spaceId), now);
        cache.put(spaceId, fresh);
        return fresh;
    }

    public List<ChannelInfo> channels(String spaceId) {
        return space(spaceId).channels();
    }

    public List<RoleInfo> roles(String spaceId) {
        return space(spaceId).roles();
    }

    public List<String> members(String spaceId) {
        return space(spaceId).memberIds();
    }

    public List<String> memberRoles(String spaceId, String userId) {
        return space(spaceId).memberRoles().getOrDefault(userId, List.of());
    }

    public boolean hasPermission(String spaceId, String userId, String permission) {
        if (permission == null || permission.isBlank()) {
            return true;
        }

        var snapshot = space(spaceId);
        if (snapshot.ownerId().equals(userId)) {
            return true;
        }

        var assignedRoleIds = Set.copyOf(snapshot.memberRoles().getOrDefault(userId, List.of()));
        for (var role : snapshot.roles()) {
            if (!assignedRoleIds.contains(role.id())) {
                continue;
            }
            if (role.permissions().contains("administrator")
                    || role.permissions().contains("manageServer")
                    || role.permissions().contains(permission)) {
                return true;
            }
        }
        return false;
    }

    public void invalidate(String spaceId) {
        if (spaceId != null && !spaceId.isBlank()) {
            cache.remove(spaceId);
        }
    }

    public void invalidateAll() {
        cache.clear();
    }

    static SpaceSnapshot parseSnapshot(JsonNode json, Instant fetchedAt) {
        var id = json.path("id").asString("");
        var ownerId = json.path("ownerId").asString("");
        var volt = json.path("volt").asInt(0);
        var level = json.path("level").asInt(0);

        var state = json.path("state");
        var server = resolveServerNode(state);
        var space = state.path("space");
        var name = firstNonBlank(
                server.path("name").asString(""),
                space.path("name").asString(""),
                state.path("name").asString(""),
                json.path("name").asString(""),
                id
        );

        var channels = parseChannels(server, space, state);
        var roles = parseRoles(server, state);
        var memberIds = parseStringList(json.path("members"));
        var memberRoles = parseMemberRoles(server, state);

        return new SpaceSnapshot(id, name, ownerId, volt, level, channels, roles, memberIds, memberRoles, fetchedAt, json);
    }

    private static JsonNode resolveServerNode(JsonNode state) {
        if (state.path("server").isObject()) {
            return state.path("server");
        }
        if (state.path("space").isObject()) {
            return state.path("space");
        }
        return state;
    }

    private static List<ChannelInfo> parseChannels(JsonNode server, JsonNode space, JsonNode state) {
        var result = new ArrayList<ChannelInfo>();
        collectChannels(server.path("channels"), "", result);
        collectCategoryChannels(server.path("layout"), result);
        collectCategoryChannels(server.path("categories"), result);

        if (result.isEmpty() && space.isObject() && space != server) {
            collectChannels(space.path("channels"), "", result);
            collectCategoryChannels(space.path("layout"), result);
            collectCategoryChannels(space.path("categories"), result);
        }

        if (result.isEmpty() && state != server) {
            collectChannels(state.path("channels"), "", result);
            collectCategoryChannels(state.path("layout"), result);
            collectCategoryChannels(state.path("categories"), result);
        }

        return List.copyOf(result);
    }

    private static void collectCategoryChannels(JsonNode categories, List<ChannelInfo> out) {
        if (!categories.isArray()) {
            return;
        }
        for (var category : categories) {
            var categoryId = category.path("id").asString("");
            collectChannels(category.path("channels"), categoryId, out);
        }
    }

    private static void collectChannels(JsonNode array, String categoryId, List<ChannelInfo> out) {
        if (!array.isArray()) {
            return;
        }
        for (var node : array) {
            var channelId = node.path("id").asString("");
            if (channelId.isEmpty()) {
                continue;
            }
            var kind = firstNonBlank(node.path("kind").asString(""), node.path("type").asString(""), "text");
            out.add(new ChannelInfo(
                    channelId,
                    node.path("name").asString(channelId),
                    kind,
                    node.path("categoryId").asString(categoryId)
            ));
        }
    }

    private static List<RoleInfo> parseRoles(JsonNode server, JsonNode state) {
        var result = new ArrayList<RoleInfo>();
        var rolesNode = server.path("roles").isArray() ? server.path("roles") : state.path("roles");
        if (!rolesNode.isArray()) {
            return List.of();
        }

        for (var node : rolesNode) {
            var roleId = node.path("id").asString("");
            if (roleId.isEmpty()) {
                continue;
            }
            var perms = new LinkedHashSet<String>();
            collectPermissions(node.path("perms"), perms);
            collectPermissions(node.path("permissions"), perms);
            result.add(new RoleInfo(roleId, node.path("name").asString(roleId), node.path("color").asString(""), perms));
        }

        return List.copyOf(result);
    }

    private static void collectPermissions(JsonNode permsNode, Set<String> out) {
        if (permsNode.isArray()) {
            for (var perm : permsNode) {
                var value = perm.asString("");
                if (!value.isEmpty()) {
                    out.add(value);
                }
            }
            return;
        }
        if (permsNode.isObject()) {
            permsNode.properties().forEach(entry -> {
                var value = entry.getValue();
                if ("allow".equals(value.asString("")) || (value.isBoolean() && value.asBoolean(false))) {
                    out.add(entry.getKey());
                }
            });
        }
    }

    private static Map<String, List<String>> parseMemberRoles(JsonNode server, JsonNode state) {
        var result = new LinkedHashMap<String, List<String>>();
        var mapNode = server.path("memberRoles").isObject() ? server.path("memberRoles") : state.path("memberRoles");
        if (mapNode.isObject()) {
            mapNode.properties().forEach(entry -> result.put(entry.getKey(), parseStringList(entry.getValue())));
        }
        return Map.copyOf(result);
    }

    private static String firstNonBlank(String... values) {
        for (var value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private static List<String> parseStringList(JsonNode array) {
        if (!array.isArray()) {
            return List.of();
        }
        var items = new ArrayList<String>();
        for (var item : array) {
            var value = item.asString("");
            if (!value.isEmpty()) {
                items.add(value);
            }
        }
        return List.copyOf(items);
    }
}

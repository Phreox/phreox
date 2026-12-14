package talk.phreox.migrator.model;

/** Full Phreox space document persisted by phreox-service. */
public record SpaceDoc(SpaceBase space, ServerState server) {
}

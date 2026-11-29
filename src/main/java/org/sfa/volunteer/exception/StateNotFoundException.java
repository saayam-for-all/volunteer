package org.sfa.volunteer.exception;

public class StateNotFoundException extends RuntimeException {

    private final String stateReference;

    public StateNotFoundException(Integer stateId) {
        this(String.valueOf(stateId));
    }

    public StateNotFoundException(String stateCode) {
        super("State code not found: " + stateCode);
        this.stateReference = stateCode;
    }

    public String getStateReference() {
        return stateReference;
    }
}

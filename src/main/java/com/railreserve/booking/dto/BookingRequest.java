package com.railreserve.booking.dto;

import java.util.List;

public class BookingRequest {

    private Long userId;

    private Long trainRunId;

    private Long sourceRouteStopId;

    private Long destinationRouteStopId;

    private List<PassengerRequest> passengers;

    public BookingRequest() {
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getTrainRunId() {
        return trainRunId;
    }

    public void setTrainRunId(Long trainRunId) {
        this.trainRunId = trainRunId;
    }

    public Long getSourceRouteStopId() {
        return sourceRouteStopId;
    }

    public void setSourceRouteStopId(Long sourceRouteStopId) {
        this.sourceRouteStopId = sourceRouteStopId;
    }

    public Long getDestinationRouteStopId() {
        return destinationRouteStopId;
    }

    public void setDestinationRouteStopId(Long destinationRouteStopId) {
        this.destinationRouteStopId = destinationRouteStopId;
    }

    public List<PassengerRequest> getPassengers() {
        return passengers;
    }

    public void setPassengers(List<PassengerRequest> passengers) {
        this.passengers = passengers;
    }
}

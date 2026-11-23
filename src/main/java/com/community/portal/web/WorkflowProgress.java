package com.community.portal.web;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

public record WorkflowProgress(
    String state,
    Step step,
    String explanation,
    OffsetDateTime changedAt,
    boolean ended,
    List<Step> parallel) {

  public record Action(String label, String href) {}

  public record Step(String owner, String next, Action action) {
    public Step(String owner, String next) {
      this(owner, next, null);
    }
  }

  public WorkflowProgress(String state, Step step, String explanation, OffsetDateTime changedAt) {
    this(state, step, explanation, changedAt, false, List.of());
  }

  public static WorkflowProgress ended(String state, String explanation, OffsetDateTime changedAt) {
    return new WorkflowProgress(state, null, explanation, changedAt, true, List.of());
  }

  public WorkflowProgress withParallel(List<Step> pending) {
    return new WorkflowProgress(state, step, explanation, changedAt, ended, List.copyOf(pending));
  }

  public static Action link(boolean allowed, String label, String href) {
    return allowed ? new Action(label, href) : null;
  }

  public static OffsetDateTime latest(OffsetDateTime... instants) {
    return Stream.of(instants)
        .filter(Objects::nonNull)
        .max(Comparator.comparing(OffsetDateTime::toInstant))
        .orElse(null);
  }
}

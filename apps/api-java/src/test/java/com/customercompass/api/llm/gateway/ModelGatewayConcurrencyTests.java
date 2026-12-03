package com.customercompass.api.llm.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import com.customercompass.api.llm.ChatMessage;
import com.customercompass.api.llm.Completion;
import com.customercompass.api.llm.LlmProperties;
import com.customercompass.api.llm.ToolDefinition;
import com.customercompass.api.llm.catalog.ModelCatalog;
import com.customercompass.api.llm.catalog.ModelCatalog.Model;
import com.customercompass.api.llm.catalog.ModelCatalog.OpenRouter;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * The model-call limit under a burst on virtual threads (ADR 0056): many callers at once, never
 * more than the limit in flight, and a caller that waits too long is told to retry instead of
 * hanging.
 */
public class ModelGatewayConcurrencyTests {

  /** A client that holds each call open and records the highest number of calls running at once. */
  static class Slow implements ModelClient {
    final AtomicInteger running = new AtomicInteger();
    final AtomicInteger peak = new AtomicInteger();
    final CountDownLatch release;

    Slow(CountDownLatch release) {
      this.release = release;
    }

    @Override
    public Completion complete(String model, String system, List<ChatMessage> messages) {
      int now = running.incrementAndGet();
      peak.accumulateAndGet(now, Math::max);
      try {
        release.await();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } finally {
        running.decrementAndGet();
      }
      return new Completion("ok", 1, 1);
    }

    @Override
    public Completion complete(
        String model,
        String system,
        List<ChatMessage> messages,
        List<ToolDefinition> tools,
        String toolChoice) {
      return complete(model, system, messages);
    }
  }

  private static ModelGateway gateway(ModelClient client, int limit, double waitSeconds) {
    var props = new LlmProperties("k", "m:free", 60, 0, 1, 30, "", limit, waitSeconds);
    var catalog =
        new ModelCatalog(new OpenRouter("m:free", List.of(), List.of(new Model("m:free", "m"))));
    return new ModelGateway(props, catalog, client, ms -> {}, Clock.systemUTC());
  }

  @Test
  void a_burst_of_virtual_threads_never_exceeds_the_limit() throws Exception {
    var release = new CountDownLatch(1);
    var slow = new Slow(release);
    var gateway = gateway(slow, 4, 30);
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      List<Future<?>> all = new ArrayList<>();
      for (int i = 0; i < 200; i++) {
        all.add(
            pool.submit(() -> gateway.generate("s", List.of(new ChatMessage("user", "q")), null)));
      }
      // wait until the first four are inside the client, then let the burst drain
      long deadline = System.currentTimeMillis() + 10_000;
      while (slow.running.get() < 4 && System.currentTimeMillis() < deadline) {
        Thread.sleep(5);
      }
      assertThat(slow.running.get()).isEqualTo(4);
      release.countDown();
      for (Future<?> f : all) {
        f.get();
      }
    }
    assertThat(slow.peak.get()).isEqualTo(4);
  }

  @Test
  void a_caller_that_waits_too_long_is_told_to_retry() throws Exception {
    var release = new CountDownLatch(1);
    var slow = new Slow(release);
    var gateway = gateway(slow, 1, 0.2);
    try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
      Future<?> first =
          pool.submit(() -> gateway.generate("s", List.of(new ChatMessage("user", "q")), null));
      while (slow.running.get() < 1) {
        Thread.sleep(5);
      }
      Future<?> second =
          pool.submit(() -> gateway.generate("s", List.of(new ChatMessage("user", "q")), null));
      try {
        second.get();
        throw new AssertionError("the second caller should have been refused");
      } catch (java.util.concurrent.ExecutionException e) {
        assertThat(e.getCause()).isInstanceOf(LlmUnavailableException.class);
        assertThat(e.getCause().getMessage()).isEqualTo(ModelGateway.BUSY_MESSAGE);
      }
      release.countDown();
      first.get();
    }
  }
}

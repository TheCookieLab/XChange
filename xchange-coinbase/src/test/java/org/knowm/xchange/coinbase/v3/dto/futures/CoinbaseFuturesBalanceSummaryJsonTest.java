package org.knowm.xchange.coinbase.v3.dto.futures;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public class CoinbaseFuturesBalanceSummaryJsonTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @Test
  public void blankMarginWindowNumbersAreNullAndBalancesStillRead() throws Exception {
    String amount = "{\"value\":\"100\",\"currency\":\"USD\",\"cbrn\":\"\"}";
    String window =
        "{\"margin_window_type\":\"FCM_MARGIN_WINDOW_TYPE_INTRADAY\","
            + "\"margin_level\":\"MARGIN_LEVEL_TYPE_BASE\",\"initial_margin\":\"\","
            + "\"maintenance_margin\":\"\",\"liquidation_buffer\":\"\",\"total_hold\":\"\","
            + "\"futures_buying_power\":\"\"}";

    CoinbaseFuturesBalanceSummary summary =
        MAPPER
            .readValue(
                "{\"balance_summary\":{\"available_margin\":" + amount
                    + ",\"liquidation_buffer_percentage\":\"1000\""
                    + ",\"intraday_margin_window_measure\":" + window
                    + ",\"overnight_margin_window_measure\":" + window + "}}",
                CoinbaseFuturesBalanceSummaryResponse.class)
            .getBalanceSummary();

    assertEquals(new BigDecimal("100"), summary.getAvailableMargin().getValue());
    for (CoinbaseMarginWindowMeasure measure :
        new CoinbaseMarginWindowMeasure[] {
          summary.getIntradayMarginWindowMeasure(), summary.getOvernightMarginWindowMeasure()
        }) {
      assertEquals("MARGIN_LEVEL_TYPE_BASE", measure.getMarginLevel());
      assertNull(measure.getInitialMargin());
      assertNull(measure.getMaintenanceMargin());
      assertNull(measure.getLiquidationBuffer());
      assertNull(measure.getTotalHold());
      assertNull(measure.getFuturesBuyingPower());
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"\"\"", "\" \"", "null"})
  public void absentLiquidationBufferIsNull(String value) throws Exception {
    assertNull(liquidationBuffer(value));
  }

  @Test
  public void suppliedLiquidationBufferKeepsItsValueAndMalformedFails() throws Exception {
    assertEquals(BigDecimal.ZERO, liquidationBuffer("\"0\""));
    assertEquals(new BigDecimal("12.5"), liquidationBuffer("\"12.5\""));
    assertThrows(JsonMappingException.class, () -> liquidationBuffer("\"abc\""));
  }

  private static BigDecimal liquidationBuffer(String value) throws Exception {
    return MAPPER
        .readValue("{\"liquidation_buffer\":" + value + "}", CoinbaseMarginWindowMeasure.class)
        .getLiquidationBuffer();
  }
}

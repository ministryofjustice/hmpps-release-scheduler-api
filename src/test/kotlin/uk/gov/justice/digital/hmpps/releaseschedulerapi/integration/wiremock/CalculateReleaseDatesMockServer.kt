package uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock

import com.github.tomakehurst.wiremock.WireMockServer
import com.github.tomakehurst.wiremock.client.WireMock.aResponse
import com.github.tomakehurst.wiremock.client.WireMock.get
import com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo
import org.junit.jupiter.api.extension.AfterAllCallback
import org.junit.jupiter.api.extension.BeforeAllCallback
import org.junit.jupiter.api.extension.BeforeEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import tools.jackson.module.kotlin.jsonMapper
import uk.gov.justice.digital.hmpps.releaseschedulerapi.domain.releasedate.ReleaseDateType
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.DataGenerator.personIdentifier
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.releasedates.CalculatedReleaseDates
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.releasedates.InboundReleaseDate
import uk.gov.justice.digital.hmpps.releaseschedulerapi.integration.wiremock.WiremockConfig.mockServerConfig
import java.time.LocalDate

class CalculateReleaseDatesMockServer : WireMockServer(mockServerConfig(8070)) {
  fun givenCalculatedReleaseDate(personIdentifier: String, releaseDate: InboundReleaseDate): InboundReleaseDate = givenCalculatedReleaseDates(personIdentifier, listOf(releaseDate)).single()

  fun givenCalculatedReleaseDates(personIdentifier: String, releaseDates: List<InboundReleaseDate>): List<InboundReleaseDate> {
    stubFor(
      get(urlPathEqualTo("/person/$personIdentifier/release-dates"))
        .withBearerToken()
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withBody(jsonMapper().writeValueAsString(CalculatedReleaseDates(personIdentifier, releaseDates)))
            .withStatus(200),
        ),
    )
    return releaseDates
  }

  fun givenReleaseDatesNotFound(personIdentifier: String) {
    stubFor(
      get(urlPathEqualTo("/person/$personIdentifier/release-dates"))
        .withBearerToken()
        .willReturn(
          aResponse()
            .withHeader("Content-Type", "application/json")
            .withStatus(404),
        ),
    )
  }

  companion object {
    fun releaseDate(type: ReleaseDateType, date: LocalDate = LocalDate.now().plusDays(14)) = InboundReleaseDate(type.name, date)
  }
}

class CalculateReleaseDatesExtension :
  BeforeAllCallback,
  AfterAllCallback,
  BeforeEachCallback {
  companion object {
    @JvmField
    val crdMockServer = CalculateReleaseDatesMockServer()
  }

  override fun beforeAll(context: ExtensionContext) {
    crdMockServer.start()
  }

  override fun beforeEach(context: ExtensionContext) {
    crdMockServer.resetRequests()
  }

  override fun afterAll(context: ExtensionContext) {
    crdMockServer.stop()
  }
}

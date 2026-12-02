package com.scrm.fsm.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.scrm.fsm.AbstractPgIntegrationTest;
import com.scrm.fsm.support.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端 REST 测试(真实 HTTP + 真实 PostgreSQL): 覆盖发布、创建实例、触发、
 * 幂等重放、脏配置 422、参数校验 400、审计查询全链路。
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class FsmApiIntegrationTest extends AbstractPgIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper om;

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private HttpHeaders jsonHeaders() {
        HttpHeaders h = new HttpHeaders();
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    @BeforeEach
    void clean() {
        truncateAll();
    }

    @Test
    @DisplayName("全链路: 发布->建实例->触发->幂等重放->审计")
    void fullHappyPathOverHttp() throws Exception {
        // 1. 发布 v1
        HttpEntity<String> publish = new HttpEntity<>(om.writeValueAsString(TestFixtures.validV1()),
                jsonHeaders());
        ResponseEntity<String> pubResp = rest.postForEntity(url("/api/flows/versions"), publish, String.class);
        assertThat(pubResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode pubBody = om.readTree(pubResp.getBody());
        assertThat(pubBody.path("success").asBoolean()).isTrue();
        assertThat(pubBody.path("data").path("version").asInt()).isEqualTo(1);

        // 2. 建实例
        Map<String, Object> createReq = Map.of(
                "instanceId", "api-1",
                "flowCode", TestFixtures.FLOW_CODE,
                "bizType", "LEAD");
        HttpEntity<String> create = new HttpEntity<>(om.writeValueAsString(createReq), jsonHeaders());
        ResponseEntity<String> createResp = rest.postForEntity(url("/api/instances"), create, String.class);
        assertThat(createResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(om.readTree(createResp.getBody()).path("data").path("currentState").asText())
                .isEqualTo("NEW");

        // 3. 触发加好友
        Map<String, Object> evt = Map.of(
                "eventId", "api-evt-1",
                "eventCode", "ADD_FRIEND",
                "eventTime", "2026-12-03T10:00:00",
                "payload", Map.of("channel", "WECHAT"));
        HttpEntity<String> trigger = new HttpEntity<>(om.writeValueAsString(evt), jsonHeaders());
        ResponseEntity<String> t1 = rest.postForEntity(
                url("/api/instances/api-1/events"), trigger, String.class);
        JsonNode t1Body = om.readTree(t1.getBody());
        assertThat(t1Body.path("data").path("accepted").asBoolean()).isTrue();
        assertThat(t1Body.path("data").path("toState").asText()).isEqualTo("FOLLOWING");

        // 4. 同 eventId 重放 -> DUPLICATE
        ResponseEntity<String> t2 = rest.postForEntity(
                url("/api/instances/api-1/events"), trigger, String.class);
        JsonNode t2Body = om.readTree(t2.getBody());
        assertThat(t2Body.path("data").path("resultStatus").asText()).isEqualTo("DUPLICATE");
        assertThat(t2Body.path("data").path("duplicate").asBoolean()).isTrue();

        // 5. 审计查询
        ResponseEntity<String> audits = rest.getForEntity(
                url("/api/instances/api-1/audits"), String.class);
        JsonNode auditArr = om.readTree(audits.getBody()).path("data");
        assertThat(auditArr.isArray()).isTrue();
        assertThat(auditArr).hasSize(1); // 仅一次真正处理(重放不新增审计)
        assertThat(auditArr.get(0).path("eventId").asText()).isEqualTo("api-evt-1");
    }

    @Test
    @DisplayName("脏配置经 HTTP 发布返回 422 且携带错误明细")
    void invalidConfigReturns422() throws Exception {
        HttpEntity<String> bad = new HttpEntity<>(
                om.writeValueAsString(TestFixtures.duplicateEdge()), jsonHeaders());
        ResponseEntity<String> resp = rest.postForEntity(url("/api/flows/versions"), bad, String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        JsonNode body = om.readTree(resp.getBody());
        assertThat(body.path("success").asBoolean()).isFalse();
        assertThat(body.path("error").path("code").asText()).isEqualTo("CONFIG_INVALID");
        assertThat(body.path("error").path("detail").isArray()).isTrue();
    }

    @Test
    @DisplayName("缺少必填 eventTime 返回 400 参数校验错误")
    void missingEventTimeReturns400() throws Exception {
        configPublishV1();
        rest.postForEntity(url("/api/instances"),
                new HttpEntity<>(om.writeValueAsString(Map.of(
                        "instanceId", "api-2", "flowCode", TestFixtures.FLOW_CODE, "bizType", "LEAD")),
                        jsonHeaders()), String.class);

        Map<String, Object> badEvt = Map.of("eventId", "no-time", "eventCode", "ADD_FRIEND");
        ResponseEntity<String> resp = rest.postForEntity(url("/api/instances/api-2/events"),
                new HttpEntity<>(om.writeValueAsString(badEvt), jsonHeaders()), String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(om.readTree(resp.getBody()).path("error").path("code").asText())
                .isEqualTo("BAD_REQUEST");
    }

    @Test
    @DisplayName("试校验接口返回 valid=false 且不落库")
    void dryValidateDoesNotPersist() throws Exception {
        HttpEntity<String> bad = new HttpEntity<>(
                om.writeValueAsString(TestFixtures.unreachableNode()), jsonHeaders());
        ResponseEntity<String> resp = rest.postForEntity(url("/api/flows/validate"), bad, String.class);
        JsonNode body = om.readTree(resp.getBody());
        assertThat(body.path("data").path("valid").asBoolean()).isFalse();
        assertThat(body.path("data").path("detail")).isNotNull();

        Integer versions = jdbc.queryForObject("select count(*) from flow_version", Integer.class);
        assertThat(versions).isZero();
    }

    private void configPublishV1() {
        rest.postForEntity(url("/api/flows/versions"),
                new HttpEntity<>(writeQuietly(TestFixtures.validV1()), jsonHeaders()), String.class);
    }

    private String writeQuietly(Object o) {
        try {
            return om.writeValueAsString(o);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    @DisplayName("查询不存在实例返回 404")
    void missingInstanceReturns404() {
        ResponseEntity<String> resp = rest.getForEntity(url("/api/instances/nope"), String.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    @DisplayName("outbox 仅记录真正的状态变更, 可被查询到")
    void outboxRecordsOnlyAcceptedChanges() throws Exception {
        configPublishV1();
        rest.postForEntity(url("/api/instances"),
                new HttpEntity<>(om.writeValueAsString(Map.of(
                        "instanceId", "api-3", "flowCode", TestFixtures.FLOW_CODE, "bizType", "LEAD")),
                        jsonHeaders()), String.class);
        Map<String, Object> evt = Map.of(
                "eventId", "api-3-evt", "eventCode", "ADD_FRIEND",
                "eventTime", "2026-12-03T10:00:00", "payload", Map.of());
        rest.postForEntity(url("/api/instances/api-3/events"),
                new HttpEntity<>(om.writeValueAsString(evt), jsonHeaders()), String.class);

        ResponseEntity<String> outbox = rest.getForEntity(
                url("/api/instances/api-3/outbox"), String.class);
        JsonNode arr = om.readTree(outbox.getBody()).path("data");
        assertThat(arr).hasSize(1);
        assertThat(arr.get(0).path("toState").asText()).isEqualTo("FOLLOWING");
        assertThat(arr.get(0).path("processed").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("列表接口返回已发布流程")
    void listFlows() throws Exception {
        configPublishV1();
        ResponseEntity<String> resp = rest.getForEntity(url("/api/flows"), String.class);
        JsonNode arr = om.readTree(resp.getBody()).path("data");
        List<String> codes = om.convertValue(arr.findValuesAsText("flowCode"),
                om.getTypeFactory().constructCollectionType(List.class, String.class));
        assertThat(codes).contains(TestFixtures.FLOW_CODE);
    }
}

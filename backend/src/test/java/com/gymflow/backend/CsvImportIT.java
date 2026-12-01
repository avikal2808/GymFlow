package com.gymflow.backend;

import com.gymflow.backend.domain.MembershipPlan;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CsvImportIT extends IntegrationTestSupport {

    @Test
    void importsValidRowsAndReportsBadOnes() throws Exception {
        Tenant tenant = createTenant("csv");
        createPlan(tenant, "Monthly", 1, "1500.00");
        createPlan(tenant, "Quarterly", 3, "4000.00");

        String existingPhone = uniquePhone();
        createMember(tenant, "Existing Member", existingPhone);
        String phoneOne = uniquePhone();
        String phoneThree = uniquePhone();
        String phoneGhost = uniquePhone();
        String join = LocalDate.now().minusDays(1).toString();

        String csv = String.join("\n",
                "name,phone,email,gender,date_of_birth,join_date,address,notes,whatsapp_opt_in,plan,plan_start,total_fee",
                row("Csv One", phoneOne, "one@example.com", "MALE", "1990-01-01", join, "Addr A", "note",
                        "true", "Monthly", join, "1500"),
                row("Csv Dup", "+91 " + phoneOne, "dup@example.com", "FEMALE", "", join, "", "", "false",
                        "Monthly", "", ""),
                row("Csv Bad", "123", "bad@example.com", "", "", join, "", "", "true", "Monthly", "", ""),
                row("Csv Existing", existingPhone, "existing@example.com", "", "", join, "", "", "true",
                        "Monthly", "", ""),
                row("Csv Ghost", phoneGhost, "ghost@example.com", "", "", join, "", "", "true", "Ghost Plan",
                        "", ""),
                row("Csv Three", phoneThree, "three@example.com", "", "", join, "", "", "true", "Quarterly",
                        join, "4000"));

        MockMultipartFile file = new MockMultipartFile("file", "members.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));

        MvcResult result = mockMvc.perform(multipart("/api/members/import")
                        .file(file)
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(6))
                .andExpect(jsonPath("$.imported").value(2))
                .andExpect(jsonPath("$.skipped").value(2))
                .andExpect(jsonPath("$.failed").value(2))
                .andExpect(jsonPath("$.rows[0].status").value("IMPORTED"))
                .andExpect(jsonPath("$.rows[1].status").value("DUPLICATE"))
                .andExpect(jsonPath("$.rows[2].status").value("INVALID"))
                .andExpect(jsonPath("$.rows[3].status").value("DUPLICATE"))
                .andExpect(jsonPath("$.rows[4].status").value("INVALID"))
                .andExpect(jsonPath("$.rows[5].status").value("IMPORTED"))
                .andReturn();

        assertThat(result.getResponse().getContentType()).contains("application/json");
        assertThat(memberRepository.countByGymIdAndArchivedFalse(tenant.gym().getId())).isEqualTo(3);
        assertThat(membershipRepository.findLiveByGym(tenant.gym().getId())).hasSize(2);
    }

    @Test
    void exportContainsFilteredMembersAndBalanceColumns() throws Exception {
        Tenant tenant = createTenant("csv-export");
        MembershipPlan plan = createPlan(tenant, "Monthly", 1, "1500.00");
        var member = createMember(tenant, "Export Person", uniquePhone());
        createMembership(tenant, member, plan, LocalDate.now().minusDays(3));

        MvcResult result = mockMvc.perform(get("/api/members/export")
                        .param("q", "Export")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andReturn();

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(result.getResponse().getContentType()).contains("text/csv");
        assertThat(result.getResponse().getHeader("Content-Disposition")).contains("attachment");
        assertThat(body).contains("OutstandingBalance");
        assertThat(body).contains("Export Person");
        assertThat(body).contains("1500.00");
        assertThat(body).doesNotContain("Another Person");
    }

    @Test
    void importTemplateHasAllSupportedColumns() throws Exception {
        Tenant tenant = createTenant("csv-template");

        MvcResult result = mockMvc.perform(get("/api/members/import/template")
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andReturn();

        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).startsWith("name,phone,email,gender,date_of_birth,join_date");
        assertThat(body).contains("plan_start");
        assertThat(body).contains("total_fee");
    }

    @Test
    void csvWithoutRequiredHeadersIsRejected() throws Exception {
        Tenant tenant = createTenant("csv-header");
        MockMultipartFile file = new MockMultipartFile("file", "bad.csv", "text/csv",
                "email,address\nx@example.com,Somewhere".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/members/import")
                        .file(file)
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CSV_HEADER"));
    }

    @Test
    void emptyFileIsRejected() throws Exception {
        Tenant tenant = createTenant("csv-empty");
        MockMultipartFile file = new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0]);

        mockMvc.perform(multipart("/api/members/import")
                        .file(file)
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPTY_FILE"));
    }

    private static String row(String... values) {
        return String.join(",", values);
    }

    @Test
    void importIsBlockedWhenMemberLimitIsReached() throws Exception {
        Tenant tenant = createTenant("csv-limit");
        tenant.gym().setActiveMemberLimit(1);
        gymRepository.save(tenant.gym());
        createMember(tenant, "Only Member", uniquePhone());

        String csv = "name,phone\nCsv Over Limit," + uniquePhone();
        MockMultipartFile file = new MockMultipartFile("file", "limit.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/members/import")
                        .file(file)
                        .header("Authorization", tenant.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.imported").value(0))
                .andExpect(jsonPath("$.rows[0].status").value("LIMIT_REACHED"));
    }
}

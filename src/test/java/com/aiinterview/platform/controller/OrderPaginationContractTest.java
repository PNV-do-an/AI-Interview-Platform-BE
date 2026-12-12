package com.aiinterview.platform.controller;

import com.aiinterview.platform.controller.commerce.OrderController;
import com.aiinterview.platform.model.repository.UserRepository;
import com.aiinterview.platform.service.commerce.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC contract only; authorization is exercised separately through the security chain. */
class OrderPaginationContractTest {
    @Test
    void adminListReturnsPageWithDefaults() throws Exception {
        OrderService service = mock(OrderService.class);
        when(service.getAllOrders(0, 20)).thenReturn(Page.empty(PageRequest.of(0, 20)));
        var mvc = MockMvcBuilders.standaloneSetup(new OrderController(service, mock(UserRepository.class))).build();
        mvc.perform(get("/api/v1/orders/admin/all"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(0));
        verify(service).getAllOrders(0, 20);
    }

    @Test
    void adminListForwardsPageParameters() throws Exception {
        OrderService service = mock(OrderService.class);
        when(service.getAllOrders(2, 10)).thenReturn(Page.empty(PageRequest.of(2, 10)));
        var mvc = MockMvcBuilders.standaloneSetup(new OrderController(service, mock(UserRepository.class))).build();
        mvc.perform(get("/api/v1/orders/admin/all").param("page", "2").param("size", "10"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.number").value(2))
                .andExpect(jsonPath("$.data.size").value(10));
        verify(service).getAllOrders(2, 10);
    }
}

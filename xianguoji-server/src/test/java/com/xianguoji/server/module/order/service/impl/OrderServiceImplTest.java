package com.xianguoji.server.module.order.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.xianguoji.server.common.config.MyBatisPlusConfig;
import com.xianguoji.server.common.event.listener.*;
import com.xianguoji.server.common.exception.BizException;
import com.xianguoji.server.common.util.StockRedisHelper;
import com.xianguoji.server.common.websocket.WsNotificationService;
import com.xianguoji.server.module.order.dto.OrderSubmitDto;
import com.xianguoji.server.module.order.dto.OrderPreviewDto;
import com.xianguoji.server.module.order.dto.RefundApplyDto;
import com.xianguoji.server.module.order.service.OrderService;
import com.xianguoji.server.module.promo.service.GroupBuyService;
import com.xianguoji.server.module.promo.service.impl.GroupBuyServiceImpl;
import com.xianguoji.server.module.promo.dto.GroupBuyLaunchDto;
import com.xianguoji.server.module.promo.service.PromoService;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import com.xianguoji.server.module.payment.*;
import com.xianguoji.server.module.payment.PaymentChannel.Result;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Actual service + MyBatis SQL + Spring transactions; only remote dependencies are substituted. */
@SpringJUnitConfig(OrderServiceImplTest.Config.class)
class OrderServiceImplTest {
    @TestConfiguration
    @EnableTransactionManagement
    @EnableAsync
    @MapperScan(basePackages = "com.xianguoji.server.module", annotationClass = Mapper.class)
    @Import({OrderServiceImpl.class, GroupBuyServiceImpl.class, OrderPaidListener.class})
    static class Config {
        @Bean com.xianguoji.server.common.config.DemoMode demoMode() {
            return new com.xianguoji.server.common.config.DemoMode(true);
        }
        @Bean PaymentBook payments(JdbcTemplate db,com.xianguoji.server.common.config.DemoMode demo) {
            var gateway=mock(PaymentChannel.class);
            when(gateway.name()).thenReturn("MOCK");
            when(gateway.close(any())).thenAnswer(call -> {
                var req=(PaymentChannel.Request)call.getArgument(0);
                return new Result(req.ref(),req.cents(),"","CLOSED","");
            });
            return new PaymentBook(db,List.of(gateway),demo,true);
        }
        @Bean DataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:order_lifecycle;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000;NON_KEYWORDS=USER", "sa", "");
        }
        @Bean SqlSessionFactory sqlSessionFactory(DataSource ds) throws Exception {
            MybatisSqlSessionFactoryBean bean = new MybatisSqlSessionFactoryBean();
            bean.setDataSource(ds);
            MybatisConfiguration configuration = new MybatisConfiguration();
            configuration.setMapUnderscoreToCamelCase(true);
            bean.setConfiguration(configuration);
            GlobalConfig global = new GlobalConfig();
            global.setMetaObjectHandler(new MyBatisPlusConfig());
            bean.setGlobalConfig(global);
            bean.setPlugins(new MyBatisPlusConfig().mybatisPlusInterceptor());
            return bean.getObject();
        }
        @Bean PlatformTransactionManager transactionManager(DataSource ds) { return new DataSourceTransactionManager(ds); }
        @Bean JdbcTemplate jdbc(DataSource ds) { return new JdbcTemplate(ds); }
        @Bean com.xianguoji.server.module.catalog.service.Inventory inventory() {
            // MySQL's UPDATE JOIN is covered in the isolated Compose suite.
            return mock(com.xianguoji.server.module.catalog.service.Inventory.class);
        }
        @Bean PromoService promo() { return mock(PromoService.class); }
        @Bean WsNotificationService notifications() { return mock(WsNotificationService.class); }
        @Bean StockRedisHelper stock() { return spy(new StockRedisHelper(mock(StringRedisTemplate.class))); }
        @Bean TaskExecutor taskExecutor() { return new SyncTaskExecutor(); }
    }

    @Autowired OrderService orders;
    @Autowired PaymentBook payments;

    private void pay(String no) {
        orders.preparePayment(1L,no,"MOCK");
        var e=payments.find(no);
        orders.settlePayment(no,new Result(e.ref(),e.cents(),"","PAID","TEST"+e.ref()),null);
    }
    private void settleRefund(String no) {
        String ref=jdbc.queryForObject("SELECT refund_no FROM payment_refund WHERE order_no=?",String.class,no);
        var e=payments.find(no);
        var result=new Result(ref,e.cents(),e.ref(),"PAID","T"+ref);
        orders.finishRefund(result);
        orders.finishRefund(result);
    }

    @Test void onlyMatchingAmountsAndOwnersCanPay() {
        String no=orders.submit(1L,submitDto());
        assertThrows(BizException.class,()->orders.preparePayment(2L,no,"MOCK"));
        assertThrows(BizException.class,()->orders.preparePayment(1L,no,"WECHAT"));
        orders.preparePayment(1L,no,"MOCK");
        var e=payments.find(no);
        assertThrows(BizException.class,()->orders.settlePayment(no,new Result(e.ref(),1,"","PAID","bad"),null));
        assertThrows(BizException.class,()->orders.settlePayment(no,new Result("bad",1700,"","PAID","bad"),null));
        assertEquals(0,orderStatus());
        orders.cancelOrder(1L,no);
        assertEquals("CLOSED",payments.find(no).state());
        assertThrows(BizException.class,()->orders.settlePayment(no,new Result(e.ref(),1700,"","PAID","late"),null));
        assertRestored();
    }

    @Test void offlineOrderCannotCompleteBeforeCollection() {
        String no=orders.submit(1L,submitDto());
        orders.preparePayment(1L,no,"OFFLINE");
        assertEquals(0,number("SELECT pay_status FROM `order`"));
        assertThrows(BizException.class,()->applyRefund(no));
        orders.acceptOrder(no);
        orders.shipOrder(no,2,null,null);
        String code=jdbc.queryForObject("SELECT pickup_code FROM `order`",String.class);
        assertThrows(BizException.class,()->orders.pickupVerify(no,code));
        var e=payments.find(no);
        assertThrows(BizException.class,()->orders.settlePayment(no,new Result(e.ref(),1700,"","PAID","X"),null));
        orders.settlePayment(no,new Result(e.ref(),1700,"","PAID","O"+e.ref()),7L);
        orders.pickupVerify(no,code);
        assertEquals(5,orderStatus());
    }

    @Test void expiredIntentCannotBeStarted() {
        String no=orders.submit(1L,submitDto());
        jdbc.update("UPDATE `order` SET created_at=?",LocalDateTime.now().minusMinutes(16));
        assertThrows(BizException.class,()->orders.preparePayment(1L,no,"MOCK"));
        assertNull(payments.find(no));
    }
    @Autowired GroupBuyService groupBuy;
    @Autowired JdbcTemplate jdbc;
    @Autowired StockRedisHelper stock;
    @Autowired PromoService promo;
    @Autowired WsNotificationService notifications;
    @Autowired com.xianguoji.server.module.catalog.mapper.ProductMapper products;
    @Autowired PlatformTransactionManager transactionManager;
    private final AtomicInteger redisStock = new AtomicInteger();

    @BeforeEach
    void seedDatabase() {
        // Entity-based H2 schema exercises transactions, not production MySQL migration compatibility.
        for (var table : TableInfoHelper.getTableInfos()) {
            StringBuilder ddl = new StringBuilder("CREATE TABLE IF NOT EXISTS ").append(table.getTableName())
                    .append(" (").append(table.getKeyColumn()).append(" BIGINT AUTO_INCREMENT PRIMARY KEY");
            for (var field : table.getFieldList()) {
                Class<?> type = field.getPropertyType();
                String sqlType = type == Integer.class ? "INT" : type == Long.class ? "BIGINT"
                        : type == BigDecimal.class ? "DECIMAL(18,2)" : type == LocalDateTime.class ? "TIMESTAMP" : "VARCHAR(12000)";
                ddl.append(", ").append(field.getColumn()).append(" ").append(sqlType);
            }
            jdbc.execute(ddl.append(")").toString());
            jdbc.update("DELETE FROM " + table.getTableName());
        }
        var migration=java.nio.file.Path.of("../database/migrations/V20270103__payments.sql");
        if(!java.nio.file.Files.exists(migration)) migration=migration.subpath(1,migration.getNameCount());
        try {
            String ddl=java.nio.file.Files.readString(migration).replaceAll(",\\s*KEY [^\\n]+?\\)","").replaceAll(" ENGINE=[^;]+","");
            for(String statement:ddl.split(";")) if(!statement.isBlank()) jdbc.execute(statement);
        } catch(java.io.IOException ex) {throw new IllegalStateException(ex);}
        for(String table:List.of("payment_order","payment_attempt","payment_refund","payment_notify","payment_exception"))
            jdbc.update("DELETE FROM "+table);
        reset(stock, promo, notifications);
        redisStock.set(10);
        doAnswer(inv -> redisStock.get()).when(stock).getStock(1L);
        doAnswer(inv -> {
            int qty = inv.getArgument(1);
            while (true) {
                int available = redisStock.get();
                if (available < qty) return false;
                if (redisStock.compareAndSet(available, available - qty)) return true;
            }
        }).when(stock).deduct(eq(1L), anyInt());
        doAnswer(inv -> { redisStock.addAndGet(inv.getArgument(1)); return null; }).when(stock).rollback(eq(1L), anyInt());
        when(promo.calculateDiscount(any())).thenReturn(BigDecimal.ZERO);
        jdbc.update("INSERT INTO shop(id,is_open) VALUES(1,1)");
        jdbc.update("INSERT INTO product(id,name,status,total_stock,sales) VALUES(1,'苹果',1,10,0)");
        jdbc.update("INSERT INTO product_sku(id,product_id,price,original_price,stock,sales,status) VALUES(1,1,10,12,10,0,1)");
        jdbc.update("INSERT INTO cart_item(id,user_id,product_id,sku_id,quantity,selected) VALUES(1,1,1,1,2,1)");
        jdbc.update("INSERT INTO pickup_point(id,status) VALUES(1,1)");
        jdbc.update("INSERT INTO coupon(id,status,amount,min_amount,scope,type,valid_type,end_time) VALUES(1,1,3,10,1,1,1,?)", LocalDateTime.now().plusDays(1));
        jdbc.update("INSERT INTO user_coupon(id,user_id,coupon_id,status,expire_at) VALUES(1,1,1,0,?)", LocalDateTime.now().plusDays(1));
    }

    @Test void directPurchaseKeepsTheSameSkuInTheBag() {
        var dto = submitDto();
        var item = new com.xianguoji.server.module.cart.dto.CartAddDto();
        item.setSkuId(1L);
        item.setQuantity(3);
        dto.setDirectBuy(item);
        var quote = orders.preview(1L, dto);
        assertEquals(3, quote.getItems().get(0).getQuantity());
        assertEquals(new BigDecimal("27.00"), quote.getPayAmount());
        dto.setExpectedAmount(quote.getPayAmount());
        orders.submit(1L, dto);
        assertEquals(2, number("SELECT quantity FROM cart_item WHERE id=1"));
        assertEquals(3, number("SELECT quantity FROM order_item"));
        assertEquals(7, number("SELECT stock FROM product_sku WHERE id=1"));
        assertEquals(1, number("SELECT status FROM user_coupon WHERE id=1"));
    }

    @Test void directPurchaseRejectsMixedSourcesAndOverstock() {
        var dto = submitDto();
        var item = new com.xianguoji.server.module.cart.dto.CartAddDto();
        item.setSkuId(1L);
        item.setQuantity(1);
        dto.setDirectBuy(item);
        dto.setCartItemIds(java.util.List.of(1L));
        assertThrows(BizException.class, () -> orders.preview(1L, dto));
        dto.setCartItemIds(null);
        item.setQuantity(11);
        assertThrows(BizException.class, () -> orders.preview(1L, dto));
        assertEquals(2, number("SELECT quantity FROM cart_item WHERE id=1"));
    }

    @Test void previewAndSubmitApplyRateToRemainingAmount() {
        jdbc.update("UPDATE coupon SET type=2,amount=0.85,scope=2,scope_product_ids='[1]'");
        jdbc.update("INSERT INTO promotion_rule(id,name,min_amount,discount,status) VALUES(1,'满20减3',20,3,1)");
        when(promo.calculateDiscount(any())).thenReturn(new BigDecimal("3.00"));
        OrderPreviewDto preview = new OrderPreviewDto();
        preview.setDeliveryType(2);
        preview.setUserCouponId(1L);
        var quote = orders.preview(1L, preview);
        assertEquals(1L, quote.getItems().get(0).getProductId());
        assertEquals(new BigDecimal("2.55"), quote.getCouponAmount());
        assertEquals(new BigDecimal("14.45"), quote.getPayAmount());
        orders.submit(1L, submitDto());
        assertEquals(quote.getPayAmount(), jdbc.queryForObject("SELECT pay_amount FROM `order`", BigDecimal.class));
    }

    @Test void foreignAddressRejectedBeforeReservation() {
        jdbc.update("INSERT INTO user_address(id,user_id) VALUES(1,2)");
        OrderPreviewDto preview = new OrderPreviewDto();
        preview.setDeliveryType(1);
        preview.setAddressId(1L);
        assertThrows(BizException.class, () -> orders.preview(1L, preview));
        OrderSubmitDto submit = submitDto();
        submit.setDeliveryType(1);
        submit.setAddressId(1L);
        assertThrows(BizException.class, () -> orders.submit(1L, submit));
        assertEquals(10, redisStock.get());
        assertEquals(0, number("SELECT COUNT(*) FROM `order`"));
    }

    @Test void checkoutRejectsStockLostAfterAddingToBag() {
        jdbc.update("UPDATE product_sku SET stock=1");
        var error = assertThrows(BizException.class, () -> orders.preview(1L, submitDto()));
        assertEquals(6001, error.getResultCode().getCode());
        assertThrows(BizException.class, () -> orders.submit(1L, submitDto()));
        assertEquals(10, redisStock.get());
        assertEquals(0, number("SELECT COUNT(*) FROM `order`"));
        assertEquals(0, number("SELECT status FROM user_coupon WHERE id=1"));
    }

    @Test void inactivePickupPointOrSkuPreventsSubmit() {
        jdbc.update("UPDATE pickup_point SET status=0");
        assertThrows(BizException.class, () -> orders.submit(1L, submitDto()));
        jdbc.update("UPDATE pickup_point SET status=1");
        jdbc.update("UPDATE product_sku SET status=0");
        assertThrows(BizException.class, () -> orders.submit(1L, submitDto()));
        assertEquals(10, redisStock.get());
    }

    private OrderSubmitDto submitDto() {
        OrderSubmitDto dto = new OrderSubmitDto();
        dto.setDeliveryType(2);
        dto.setPickupPointId(1L);
        dto.setUserCouponId(1L);
        dto.setPayMethod("mock");
        return dto;
    }
    private int number(String sql) { return jdbc.queryForObject(sql, Integer.class); }
    private int orderStatus() { return number("SELECT status FROM `order`"); }
    private void assertRestored() {
        assertEquals(10, number("SELECT stock FROM product_sku WHERE id=1"));
        assertEquals(10, number("SELECT total_stock FROM product WHERE id=1"));
        assertEquals(10, redisStock.get());
        assertEquals(0, number("SELECT status FROM user_coupon WHERE id=1"));
        assertNull(jdbc.queryForObject("SELECT order_id FROM user_coupon WHERE id=1", Long.class));
    }

    private int paidSales() {
        return products.selectOne(com.xianguoji.server.module.catalog.mapper.ProductMapper.paidProducts()).getSales();
    }

    @Test void submissionLogsPendingPaymentAndNotifiesOnlyOnceAfterPayment() {
        String no = orders.submit(1L, submitDto());
        assertEquals(0, orderStatus());
        assertEquals(0, number("SELECT to_status FROM order_status_log"));
        assertEquals(new BigDecimal("17.00"), jdbc.queryForObject("SELECT pay_amount FROM `order`", BigDecimal.class));
        assertEquals(8, redisStock.get());
        assertEquals(0, paidSales());
        verifyNoInteractions(notifications);
        pay(no);
        pay(no);
        assertEquals(1, orderStatus());
        assertEquals(1, number("SELECT pay_status FROM `order`"));
        assertEquals(2, number("SELECT COUNT(*) FROM order_status_log"));
        assertEquals(2, paidSales());
        verify(notifications, times(1)).notifyNewOrder(eq(no), eq("17.00"), eq("自提"));
    }

    @Test void lateFailureRollsBackDatabaseAndRedisReservation() {
        doThrow(new IllegalStateException("pricing unavailable")).when(promo).calculateDiscount(any());
        assertThrows(IllegalStateException.class, () -> orders.submit(1L, submitDto()));
        assertEquals(0, number("SELECT COUNT(*) FROM `order`"));
        assertEquals(1, number("SELECT COUNT(*) FROM cart_item"));
        assertRestored();
        verifyNoInteractions(notifications);
    }

    @Test void outerTransactionRollbackCompensatesEvenAfterServiceReturns() {
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            orders.submit(1L, submitDto());
            assertEquals(8, redisStock.get());
            verifyNoInteractions(notifications);
            tx.setRollbackOnly();
        });
        assertRestored();
        assertEquals(0, number("SELECT COUNT(*) FROM `order`"));
        verifyNoInteractions(notifications);
    }

    @Test void manualCancellationReleasesStockCouponAndSalesExactlyOnce() {
        String no = orders.submit(1L, submitDto());
        orders.cancelOrder(1L, no);
        assertEquals(6, orderStatus());
        assertRestored();
        assertThrows(BizException.class, () -> orders.cancelOrder(1L, no));
        verify(stock, times(1)).rollback(1L, 2);
        assertEquals(0, paidSales());
    }

    @Test void rolledBackCancellationKeepsRedisAndUnpaidSales() {
        String no = orders.submit(1L, submitDto());
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            orders.cancelOrder(1L, no);
            assertEquals(8, redisStock.get());
            tx.setRollbackOnly();
        });
        assertEquals(0, orderStatus());
        assertEquals(8, number("SELECT stock FROM product_sku WHERE id=1"));
        assertEquals(8, redisStock.get());
        assertEquals(1, number("SELECT status FROM user_coupon WHERE id=1"));
        assertEquals(0, paidSales());
    }

    @Test void expiryUsesSameResourceReleaseAndIgnoresNewOrders() {
        String no = orders.submit(1L, submitDto());
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(15);
        orders.cancelExpiredOrder(no, cutoff);
        assertEquals(0, orderStatus());
        jdbc.update("UPDATE `order` SET created_at=?", cutoff.minusMinutes(1));
        orders.cancelExpiredOrder(no, cutoff);
        orders.cancelExpiredOrder(no, cutoff);
        assertEquals(6, orderStatus());
        assertRestored();
        verify(stock, times(1)).rollback(1L, 2);
    }

    @Test void expiredCouponIsReturnedAsExpiredInsteadOfUsable() {
        String no = orders.submit(1L, submitDto());
        jdbc.update("UPDATE user_coupon SET expire_at=?", LocalDateTime.now().minusMinutes(1));
        orders.cancelOrder(1L, no);
        assertEquals(2, number("SELECT status FROM user_coupon WHERE id=1"));
        assertEquals(10, redisStock.get());
    }

    @Test void invalidCouponRejectsWholeOrderAndRestoresStock() {
        jdbc.update("UPDATE user_coupon SET expire_at=?", LocalDateTime.now().minusMinutes(1));
        assertThrows(BizException.class, () -> orders.submit(1L, submitDto()));
        assertEquals(10, redisStock.get());
        assertEquals(10, number("SELECT stock FROM product_sku WHERE id=1"));
        assertEquals(0, number("SELECT COUNT(*) FROM `order`"));
    }

    @Test void nonMockPaymentCannotBeMarkedRefunded() {
        String no = orders.submit(1L, submitDto());
        pay(no);
        jdbc.update("UPDATE `order` SET pay_method='wechat'");
        assertThrows(BizException.class, () -> orders.rejectOrder(no, "缺货"));
        assertEquals(1, orderStatus());
        assertEquals(0, number("SELECT COUNT(*) FROM refund"));
        String refund = applyRefund(no);
        assertThrows(BizException.class, () -> orders.approveRefund(refund));
        assertEquals(7, orderStatus());
        assertEquals(1, number("SELECT pay_status FROM `order`"));
        assertEquals(0, number("SELECT status FROM refund"));
    }

    @Test void merchantRejectionCompletesRefundAndReleasesResources() {
        String no = orders.submit(1L, submitDto());
        pay(no);
        orders.rejectOrder(no, "今日缺货");
        assertEquals(7,orderStatus());
        settleRefund(no);
        assertEquals(8, orderStatus());
        assertEquals(2, number("SELECT pay_status FROM `order`"));
        assertEquals(3, number("SELECT status FROM refund"));
        assertEquals("MOCK", jdbc.queryForObject("SELECT refund_channel FROM refund", String.class));
        assertRestored();
        assertThrows(BizException.class, () -> orders.rejectOrder(no, "重复拒单"));
        assertEquals(1, number("SELECT COUNT(*) FROM refund"));
    }

    private String applyRefund(String no) {
        RefundApplyDto dto = new RefundApplyDto();
        dto.setOrderNo(no); dto.setType(1); dto.setReason("不需要了");
        orders.applyRefund(1L, dto);
        return jdbc.queryForObject("SELECT refund_no FROM refund", String.class);
    }

    @Test void unshippedRefundReleasesResourcesAndIsIdempotent() {
        String no = orders.submit(1L, submitDto());
        pay(no);
        String refund = applyRefund(no);
        orders.approveRefund(refund);
        orders.approveRefund(refund);
        assertEquals(7,orderStatus());
        assertEquals(8, redisStock.get());
        settleRefund(no);
        assertEquals(8, orderStatus());
        assertRestored();
        verify(stock, times(1)).rollback(1L, 2);
    }

    @Test void rejectedRefundRestoresRecordedOrderState() {
        String no = orders.submit(1L, submitDto());
        pay(no);
        orders.acceptOrder(no);
        String refund = applyRefund(no);
        orders.rejectRefund(refund, "请联系客服");
        assertEquals(2, orderStatus());
        assertEquals(2, number("SELECT status FROM refund"));
        assertEquals(8, redisStock.get());
    }

    @Test void shippedRefundDoesNotAutomaticallyRestockPerishableGoods() {
        String no = orders.submit(1L, submitDto());
        pay(no);
        orders.acceptOrder(no);
        orders.shipOrder(no, 1, "配送员", "");
        orders.approveRefund(applyRefund(no));
        settleRefund(no);
        assertEquals(8, orderStatus());
        assertEquals(8, redisStock.get());
        assertEquals(8, number("SELECT stock FROM product_sku WHERE id=1"));
    }

    @Test void committedPaymentWinsAgainstWaitingTimeout() throws Exception {
        String no = orders.submit(1L, submitDto());
        orders.preparePayment(1L,no,"MOCK");
        var e=payments.find(no);
        jdbc.update("UPDATE `order` SET created_at=?", LocalDateTime.now().minusHours(1));
        CountDownLatch paid = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> payment = executor.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                orders.settlePayment(no,new Result(e.ref(),e.cents(),"","PAID","T"+e.ref()),null);
                paid.countDown();
                await(commit);
            }));
            assertTrue(paid.await(5, TimeUnit.SECONDS));
            Future<?> timeout = executor.submit(() -> orders.cancelExpiredOrder(no, LocalDateTime.now().minusMinutes(15)));
            commit.countDown();
            payment.get(5, TimeUnit.SECONDS);
            timeout.get(5, TimeUnit.SECONDS);
            assertEquals(1, orderStatus());
            assertEquals(8, redisStock.get());
            verify(stock, never()).rollback(anyLong(), anyInt());
        } finally { commit.countDown(); executor.shutdownNow(); }
    }

    @Test void concurrentOrdersCannotOversell() throws Exception {
        redisStock.set(3);
        jdbc.update("UPDATE product_sku SET stock=3");
        jdbc.update("INSERT INTO cart_item(id,user_id,product_id,sku_id,quantity,selected) VALUES(2,2,1,1,2,1)");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = List.of(1L, 2L).stream().map(uid -> executor.submit(() -> {
                await(start);
                OrderSubmitDto dto = submitDto(); dto.setUserCouponId(null);
                try { orders.submit(uid, dto); return true; }
                catch (BizException expected) { return false; }
            })).toList();
            start.countDown();
            int successes = 0;
            for (Future<Boolean> result : results) if (result.get(5, TimeUnit.SECONDS)) successes++;
            assertEquals(1, successes);
            assertEquals(1, number("SELECT stock FROM product_sku WHERE id=1"));
            assertEquals(1, redisStock.get());
            assertEquals(1, number("SELECT COUNT(*) FROM `order`"));
        } finally { start.countDown(); executor.shutdownNow(); }
    }

    private GroupBuyLaunchDto groupBuyDto() {
        jdbc.update("INSERT INTO group_buy_activity(id,product_id,sku_id,group_size,group_price,valid_hours,start_time,end_time,status,total_join_count,success_count) VALUES(1,1,1,3,8,24,?,?,1,0,0)", LocalDateTime.now().minusDays(1), LocalDateTime.now().plusDays(1));
        GroupBuyLaunchDto dto = new GroupBuyLaunchDto();
        dto.setActivityId(1L); dto.setDeliveryType(2); dto.setPickupPointId(1L); dto.setPayMethod("mock");
        return dto;
    }

    @Test void groupBuyReservationAlsoRollsBackWithOuterTransaction() {
        GroupBuyLaunchDto dto = groupBuyDto();
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            groupBuy.launch(1L, dto);
            assertEquals(9, redisStock.get());
            tx.setRollbackOnly();
        });
        assertEquals(10, redisStock.get());
        assertEquals(10, number("SELECT stock FROM product_sku WHERE id=1"));
        assertEquals(0, number("SELECT COUNT(*) FROM group_buy_instance"));
        assertEquals(0, number("SELECT COUNT(*) FROM `order`"));
    }

    @Test void expiredPaidGroupBuyRecordsRefundAndReleasesInventoryOnce() {
        groupBuy.launch(1L, groupBuyDto());
        String no = jdbc.queryForObject("SELECT order_no FROM `order`", String.class);
        pay(no);
        jdbc.update("UPDATE group_buy_instance SET expire_at=?", LocalDateTime.now().minusHours(1));
        groupBuy.scanExpiredInstances();
        groupBuy.scanExpiredInstances();
        assertEquals(7,orderStatus());
        settleRefund(no);
        assertEquals(8, orderStatus());
        assertEquals(2, number("SELECT pay_status FROM `order`"));
        assertEquals(3, number("SELECT status FROM refund"));
        assertEquals("MOCK", jdbc.queryForObject("SELECT refund_channel FROM refund", String.class));
        assertEquals(10, number("SELECT stock FROM product_sku WHERE id=1"));
        assertEquals(10, redisStock.get());
        verify(stock, times(1)).rollback(1L, 1);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting for test transaction");
        } catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new IllegalStateException(ex); }
    }
}

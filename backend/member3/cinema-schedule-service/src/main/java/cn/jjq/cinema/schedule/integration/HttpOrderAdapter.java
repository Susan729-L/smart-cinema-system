package cn.jjq.cinema.schedule.integration;

import cn.jjq.cinema.schedule.api.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.web.client.*;
import org.springframework.http.*;
import java.util.List;

@Component
@ConditionalOnProperty(name="cinema.orders.transport",havingValue="http")
public class HttpOrderAdapter implements OrderIntegrationPort {
    private final RestTemplate discovery,direct;
    private final String base,service,token;
    public HttpOrderAdapter(@Qualifier("orderServiceClient") RestTemplate discovery,
            @Value("${ORDER_SERVICE_URL:}") String base,@Value("${ORDER_SERVICE_NAME:cinema-order-service}") String service,
            @Value("${ORDER_SERVICE_BEARER_TOKEN:}") String token){
        this.discovery=discovery;this.direct=client();this.base=base;this.service=service;this.token=token;
    }
    static RestTemplate client(){
        var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();factory.setConnectTimeout(3000);factory.setReadTimeout(5000);
        var client=new RestTemplate(factory);client.getInterceptors().add(cn.jjq.cinema.schedule.support.TraceContext.propagation());return client;
    }
    @Override public OrderContracts.Result progress(String operationId){
        var headers=new HttpHeaders();if(!token.isBlank())headers.setBearerAuth(token);
        try{return (base.isBlank()?discovery:direct).exchange((base.isBlank()?"http://"+service:base)+"/internal/orders/operations/"+operationId,HttpMethod.GET,new HttpEntity<>(headers),OrderContracts.Result.class).getBody();}
        catch(HttpClientErrorException.NotFound ex){return null;}
        catch(RestClientException ex){throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"订单操作进度暂不可查询");}
    }
    @Override public OrderContracts.Result exchange(String action,long id,OrderContracts.Command command){
        var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);
        if(!token.isBlank())headers.setBearerAuth(token);
        try {
            String url=(base.isBlank()?"http://"+service:base)+"/internal/orders/showtimes/"+id+"/"+action;
            var result=(base.isBlank()?discovery:direct).postForObject(url,new HttpEntity<>(command,headers),OrderContracts.Result.class);
            if(result==null||!command.operationId().equals(result.operationId())||command.version()!=result.version())
                throw new ApiException(HttpStatus.BAD_GATEWAY,"订单响应operationId/version不匹配");
            return result;
        } catch(RestClientResponseException ex){
            throw new ApiException(ex.getStatusCode().value()==409?HttpStatus.CONFLICT:HttpStatus.SERVICE_UNAVAILABLE,"订单协调失败，需按operationId查询进度并重试");
        } catch(RestClientException ex){throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"订单服务暂不可用，保留待补偿状态");}
    }
    public void beforeShowtimeUpdate(Models.Showtime previous,Models.ShowtimeInput proposed){}
    public void beforeShowtimeCancellation(Models.Showtime showtime){}
    public List<Models.SeatStatus> seatsForShowtime(long id){
        var headers=new HttpHeaders();if(!token.isBlank())headers.setBearerAuth(token);
        try {
            var rows=(base.isBlank()?discovery:direct).exchange(
                (base.isBlank()?"http://"+service:base)+"/internal/orders/showtimes/"+id+"/seats",
                HttpMethod.GET,new HttpEntity<>(headers),com.fasterxml.jackson.databind.JsonNode.class).getBody();
            if(rows==null||!rows.isArray()||rows.isEmpty())throw new IllegalArgumentException();
            var result=new java.util.ArrayList<Models.SeatStatus>();var ids=new java.util.HashSet<Long>();
            var occupancyIds=new java.util.HashSet<Long>();var codes=new java.util.HashSet<String>();
            for(var row:rows){
                long seatId=row.path("seatId").asLong(),occupiedId=row.path("showtimeSeatId").asLong();
                String code=row.path("seatCode").asText(),status=row.path("status").asText();
                int seatRow=row.path("row").asInt(),number=row.path("number").asInt();
                if(seatId<=0||occupiedId<=0||seatRow<=0||number<=0||code.isBlank()
                    ||!java.util.Set.of("AVAILABLE","HELD","SOLD").contains(status)||!ids.add(seatId)
                    ||!occupancyIds.add(occupiedId)||!codes.add(code))throw new IllegalArgumentException();
                result.add(new Models.SeatStatus(code,status,seatId,occupiedId,seatRow,number));
            }
            return List.copyOf(result);
        } catch(RestClientResponseException ex){
            int code=ex.getStatusCode().value();
            throw new ApiException(code==404?HttpStatus.NOT_FOUND:code==409?HttpStatus.CONFLICT:HttpStatus.SERVICE_UNAVAILABLE,
                "订单座位查询不可用或场次不可售");
        } catch(RestClientException ex){throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"订单座位查询暂不可用");}
        catch(IllegalArgumentException ex){throw new ApiException(HttpStatus.BAD_GATEWAY,"订单返回的座位标识或状态不合法");}
    }
    @Configuration @ConditionalOnProperty(name="cinema.orders.transport",havingValue="http")
    static class Clients {
        @Bean("orderServiceClient") @LoadBalanced RestTemplate orders(){return client();}
    }
}

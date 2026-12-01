package com.lintech.aiservicesmonitor.analytics;

import org.jsoup.Jsoup;
import org.jsoup.parser.Parser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.math.*;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/market")
class ExchangeRates {
    private final JdbcClient db;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private static final String BASE="https://www.cbr.ru/scripts/XML_daily.asp?date_req=";

    ExchangeRates(JdbcClient db) { this.db=db; }

    record Quote(LocalDate date, LocalDate effectiveDate, BigDecimal rubPerUsd, String source) {
        BigDecimal convert(BigDecimal amount, String original, String target) {
            if (amount == null || original.equals(target)) return amount;
            if (original.equals("USD") && target.equals("RUB")) return amount.multiply(rubPerUsd).setScale(8,RoundingMode.HALF_UP);
            if (original.equals("RUB") && target.equals("USD")) return amount.divide(rubPerUsd,8,RoundingMode.HALF_UP);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported currency");
        }
    }

    @GetMapping("/fx")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public Quote quote(@RequestParam LocalDate date) {
        if(date.isAfter(LocalDate.now(ZoneOffset.UTC))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Future exchange date");
        var stored=db.sql("SELECT effective_date,rub_per_usd,source FROM usd_rub_rate WHERE requested_date=:date")
                .param("date",date).query((r,n)->new Quote(date,r.getObject(1,LocalDate.class),r.getBigDecimal(2),r.getString(3)));
        var cached=stored.optional();
        if(cached.isPresent()) return cached.get();
        String url=BASE+date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        try {
            var req=HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12)).GET().build();
            var response=http.send(req,HttpResponse.BodyHandlers.ofString(java.nio.charset.Charset.forName("windows-1251")));
            if(response.statusCode()!=200) throw new IllegalStateException("HTTP "+response.statusCode());
            Quote quote=parse(date,url,response.body());
            db.sql("INSERT INTO usd_rub_rate VALUES (:date,:effective,:rate,:source) ON CONFLICT DO NOTHING")
                    .params(Map.of("date",date,"effective",quote.effectiveDate,"rate",quote.rubPerUsd,"source",url)).update();
            return stored.single();
        } catch(Exception ex) {
            if(ex instanceof InterruptedException) Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Official exchange rate unavailable",ex);
        }
    }

    static Quote parse(LocalDate date,String url,String xml) {
        var doc=Jsoup.parse(xml,"",Parser.xmlParser());
        var root=doc.selectFirst("ValCurs");
        var effective=LocalDate.parse(root.attr("Date"),DateTimeFormatter.ofPattern("dd.MM.yyyy"));
        if(effective.isAfter(date)) throw new IllegalArgumentException("Unexpected effective date");
        var usd=root.select("Valute").stream().filter(v->v.select("CharCode").text().equals("USD")).findFirst().orElseThrow();
        var rate=new BigDecimal(usd.select("Value").text().replace(',','.')).divide(new BigDecimal(usd.select("Nominal").text()));
        if(rate.signum()<=0) throw new IllegalArgumentException("Invalid exchange rate");
        return new Quote(date,effective,rate,url);
    }
}

package org.springframework.samples.petclinic.rest.controller.v1;

import javax.sql.DataSource;
import java.util.concurrent.Semaphore;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class DatabaseHealthController {

    private final JdbcTemplate jdbc;
    // DB가 느릴 때 외부 검사 요청이 진료용 연결 풀을 여러 개씩 기다리지 않도록 제한한다.
    private final Semaphore probePermit = new Semaphore(1);

    public DatabaseHealthController(DataSource dataSource) {
        // 진료 API와 같은 접속 정보와 연결 풀로 검사해야 별도 DB만 정상인 상황을 피할 수 있다.
        this.jdbc = new JdbcTemplate(dataSource);
        // SQL 실행 대기를 제한한다. 연결 풀에서 접속을 기다리는 시간은 기존 Hikari 설정을 따른다.
        this.jdbc.setQueryTimeout(1);
    }

    @GetMapping(value = "/api/health/database", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> database() {
        if (!probePermit.tryAcquire()) {
            return unavailable();
        }
        try {
            // SELECT 1만으로는 보호자 테이블 접근 권한을 확인할 수 없다.
            // 실제 테이블을 최대 한 행만 읽되 개인정보를 가져오지 않고, 빈 DB도 정상으로 본다.
            this.jdbc.query("SELECT 1 FROM owners LIMIT 1", result -> { return null; });
            // 성공 응답을 캐시하면 DB가 고장 난 뒤에도 이전 정상 결과가 반환될 수 있다.
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body("PETCLINIC_DB_OK");
        }
        catch (DataAccessException ex) {
            // 공개 경로이므로 예외에 들어 있는 DB 주소·SQL·인증 정보는 응답에 포함하지 않는다.
            return unavailable();
        }
        finally {
            probePermit.release();
        }
    }

    private ResponseEntity<String> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .cacheControl(CacheControl.noStore()).body("PETCLINIC_DB_UNAVAILABLE");
    }
}

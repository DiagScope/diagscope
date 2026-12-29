package example.precision;

import java.util.List;
import org.springframework.stereotype.Repository;

@Repository
public interface EntryRepository {
    String save(String id);

    String findById(String id);

    List<String> findAll();

    String load(String id);

    void create(String id);

    void charge(String id) throws PaymentException;
}

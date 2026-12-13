package local.hyinit.features.structure;

import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.schema.config.Schema;
import com.hypixel.hytale.codec.validation.ValidationResults;
import com.hypixel.hytale.codec.validation.Validator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class RecordingValidator implements Validator<String> {
    public final List<String> accepted = new CopyOnWriteArrayList<>();

    @Override
    public void accept(String value, ValidationResults results) {
        accepted.add(value);
    }

    @Override
    public void updateSchema(SchemaContext context, Schema target) {}
}

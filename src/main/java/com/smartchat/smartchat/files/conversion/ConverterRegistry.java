package com.smartchat.smartchat.files.conversion;

import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** All {@link Converter} beans; answers "what can this file become?" and "who converts it?". */
@Component
public class ConverterRegistry {

    private final List<Converter> converters;

    public ConverterRegistry(List<Converter> converters) {
        this.converters = converters.stream()
                .sorted(Comparator.comparing(Converter::target))
                .toList();
    }

    /** The formats a file of this type can be converted to, in a stable order. */
    public List<Converter> targetsFor(String contentType) {
        return converters.stream().filter(c -> c.accepts(contentType)).toList();
    }

    public Optional<Converter> find(String contentType, ConversionFormat target) {
        return converters.stream()
                .filter(c -> c.target() == target && c.accepts(contentType))
                .findFirst();
    }
}

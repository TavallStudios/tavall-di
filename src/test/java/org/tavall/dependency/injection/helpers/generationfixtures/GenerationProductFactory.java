package org.tavall.dependency.injection.helpers.generationfixtures;

import org.tavall.dependency.DependencyAccess;
import org.tavall.dependency.GenerationOwnedDependencyAccess;
import org.tavall.dependency.IDependencyFactory;
import org.tavall.dependency.annotations.ProvidedDependency;

@ProvidedDependency(GenerationProductFactory.Product.class)
public final class GenerationProductFactory extends GenerationOwnedDependencyAccess
        implements IDependencyFactory<GenerationProductFactory.Product>, DependencyAccess<IGenerationReader> {
    @Override
    public Product create() {
        return new Product(getInstance().read());
    }

    public record Product(String value) { }
}

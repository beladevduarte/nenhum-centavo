package nenhumcentavo.operador;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.Kind;
import io.fabric8.kubernetes.model.annotation.Plural;
import io.fabric8.kubernetes.model.annotation.Singular;
import io.fabric8.kubernetes.model.annotation.Version;

@Group("beladevduarte.github.io")
@Version("v1")
@Kind("Experimento")
@Singular("experimento")
@Plural("experimentos")
public class Experimento extends CustomResource<Especificacao, Situacao> implements Namespaced {
}

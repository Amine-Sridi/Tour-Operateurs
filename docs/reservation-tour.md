# Réservation de tour : hôtel, avion, paiement et compensation

Le service `tour-service` réserve un vol, une chambre et un paiement répartis dans trois services et trois bases. Une transaction ACID classique ne peut pas couvrir les trois. La cohérence est donc assurée par une saga.

## Les trois choix de conception

Le chapitre 4 demande de décider sur trois dimensions.

| Dimension | Choix | Raison | Ce que l'on accepte |
|---|---|---|---|
| Communication | Synchrone (REST) | Le client attend une réponse immédiate, et aucun broker n'est à installer | Couplage temporel, réduit par les timeouts et le disjoncteur |
| Consistance | À terme (saga) | L'atomicité bloquerait les trois services pendant toute la réservation | Des états intermédiaires visibles quelques instants |
| Coordination | Orchestration | Le déroulement, l'état et la gestion des erreurs sont au même endroit | L'orchestrateur est un point de défaillance unique, d'où la reprise après arrêt |

L'orchestrateur ne contient aucune règle des participants : c'est chaque service qui décide s'il accepte une réservation ou un débit. On reste sur le principe *smart endpoints, dumb pipes*, sans recréer un ESB.

## Déroulement

1. **Vérifier**, sans rien modifier : sièges, chambres, prix, solde. Une demande perdue d'avance s'arrête ici.
2. **Réserver les sièges**, puis **les chambres**, puis **débiter le compte**. Chaque étape est une transaction locale du service appelé.
3. **Compenser** en ordre inverse si une étape échoue.

```mermaid
sequenceDiagram
    actor C as Client
    participant T as Tour
    participant V as Vols
    participant H as Hôtel
    participant P as Paiement
    C->>T: POST /reservations
    T->>V: disponibilité et prix
    T->>H: disponibilité et prix
    T->>P: solde suffisant ?
    T->>V: réserver les sièges
    T->>H: réserver les chambres
    T->>P: débiter
    alt débit accepté
        T-->>C: 201 CONFIRMEE
    else solde insuffisant
        P-->>T: 422
        T->>H: libérer les chambres
        T->>V: libérer les sièges
        T-->>C: 422 REFUSEE
    end
```

**Pourquoi le paiement en dernier ?** Rendre un siège ne se voit pas. Rembourser un client laisse deux lignes sur son compte. En payant à la fin, on ne rembourse que dans deux cas : une annulation demandée par le client, ou un débit dont la réponse s'est perdue.

Les spécifications 01 à 04 prévoyaient le paiement en premier. L'ordre a été changé pour cette raison.

## États d'une réservation

```mermaid
stateDiagram-v2
    [*] --> EN_COURS
    EN_COURS --> CONFIRMEE: trois étapes réussies
    EN_COURS --> COMPENSATION_EN_COURS: refus, panne ou arrêt
    CONFIRMEE --> COMPENSATION_EN_COURS: annulation par le client
    COMPENSATION_EN_COURS --> REFUSEE: refus métier
    COMPENSATION_EN_COURS --> ECHOUEE: panne technique
    COMPENSATION_EN_COURS --> ANNULEE: annulation
    COMPENSATION_EN_COURS --> INTERVENTION_REQUISE: compensation refusée
```

`EN_COURS` et `COMPENSATION_EN_COURS` sont transitoires. Une saga n'y reste que tant qu'un service est en panne.

## Tolérance aux pannes

Chaque appel passe par `ServiceDistant`, qui combine quatre patrons.

```mermaid
flowchart LR
    A[Appel] --> B{Bulkhead<br/>10 appels max} --> C{Disjoncteur<br/>fermé ?} --> D[HTTP avec timeout] -->|échec| E[Retry : attente] --> C
    D -->|réponse| F[Résultat]
```

### Le point délicat : le résultat incertain

Le cours le précise à propos du timeout : un appel sans réponse ne permet pas de supposer que le service n'a rien fait. Le code distingue donc trois résultats.

| Ce que l'orchestrateur observe | Conclusion | Suite |
|---|---|---|
| Réponse 4xx | Refusé, rien n'est fait | Compenser les étapes précédentes |
| Connexion impossible, ou disjoncteur ouvert avant tout envoi | Jamais envoyé, rien n'est fait | Compenser les étapes précédentes |
| Timeout ou réponse 5xx | **Incertain** | Compenser les étapes sûres, puis lever le doute |

Pour lever le doute, la reprise renvoie la même demande avec la même clé d'idempotence. Si l'opération était déjà faite, elle n'est pas refaite. Sinon, elle est faite ou refusée. Dans tous les cas le résultat est alors connu, et l'étape faite est compensée.

### Comportement par panne

| Panne | Réaction | Réponse au client |
|---|---|---|
| Erreur passagère | Retry | 201 |
| Réponse perdue une fois | Retry avec la même clé, pas de double débit | 201 |
| Service arrêté avant la réservation | Aucune modification | 503 |
| Service arrêté pendant la saga | Compensation des étapes faites | 503 |
| Résultat incertain | Compensation partielle, puis reprise automatique | 202, à suivre avec `Location` |
| Service arrêté pendant une compensation | Les autres étapes sont compensées, celle-ci est réessayée | 202 |
| Arrêt brutal de l'orchestrateur | Au redémarrage, la saga est annulée et compensée | Connexion coupée, l'état se lit avec `GET` |
| Panne prolongée | Disjoncteur ouvert, réponse immédiate | 503 |

## Garanties

| Propriété | Comment elle est obtenue |
|---|---|
| **Une opération n'est appliquée qu'une fois** | L'orchestrateur envoie au moins une fois (retry, reprise), le participant dédoublonne avec la clé |
| **Un client ne réserve pas deux fois par erreur** | `Idempotency-Key` sur `POST /reservations`, avec une contrainte d'unicité en base |
| **Aucune saga oubliée** | L'intention est écrite en base **avant** chaque appel, le résultat après. Un arrêt entre les deux laisse une trace que la reprise retrouve |
| **Une seule exécution à la fois** | Verrou avec expiration et `@Version`. Une exécution qui a perdu son verrou ne peut plus écrire |
| **Payé implique confirmé** | L'étape de paiement et le statut `CONFIRMEE` sont enregistrés dans la même transaction |

## Convergence et cohérence

**Cohérence locale, immédiate.** Dans chaque service, le stock et le solde sont toujours valides : jamais négatifs, jamais utilisés deux fois.

**Cohérence globale, à terme.** Entre deux étapes, un siège peut être réservé alors que rien n'est encore payé. À la fin, il ne reste que deux possibilités : tout est réservé et payé, ou tout est revenu à l'état initial. C'est l'exemple du virement bancaire du chapitre 4.

**Convergence.** Tant qu'une saga est transitoire, elle est reprise, avec une attente qui double de 5 s à 60 s. Elle atteint son état final dès que les services concernés répondent. L'ordre des reprises n'a pas d'importance, puisque chaque action est idempotente.

**Isolation.** Une saga n'isole pas : un autre client peut voir un siège indisponible, puis le revoir libre après une compensation. C'est acceptable ici. Le verrou optimiste empêche la survente, qui serait le vrai problème.



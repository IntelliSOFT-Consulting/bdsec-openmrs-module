package org.openmrs.module.odooconnector.api.impl;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.Patient;
import org.openmrs.Visit;
import org.openmrs.module.odooconnector.OdooBillingPaymentStatus;
import org.openmrs.module.odooconnector.api.dao.OdooBillingPaymentStatusDao;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.Assert.assertThat;

/**
 * Gate-evaluation tests for {@link OdooBillingPaymentStatusServiceImpl}. Uses an in-memory DAO
 * stub rather than Mockito so the suite can run on JDKs where Mockito 1.9.5 cannot create mocks.
 */
public class OdooBillingPaymentStatusServiceImplTest {

    private static final String PATIENT = "BDSEC200018";
    private static final String OTHER_PATIENT = "BDSEC200099";
    private static final Integer VISIT = 32;
    private static final Integer OTHER_VISIT = 99;
    private static final Integer PRIOR_VISIT = 31;

    private InMemoryBillingDao dao;
    private TestableService service;

    @Before
    public void setUp() {
        dao = new InMemoryBillingDao();
        service = new TestableService(dao);
    }

    @Test
    public void consultationPaid_isAllowed() {
        dao.add(record(1, PATIENT, VISIT, "CONSULTATION", "PAID", ts("2026-09-16 11:15:25")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
    }

    @Test
    public void consultationWaived_isAllowed() {
        dao.add(record(1, PATIENT, VISIT, "CONSULTATION", "WAIVED", ts("2026-09-16 11:15:25")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
    }

    @Test
    public void consultationCredit_isAllowed() {
        dao.add(record(1, PATIENT, VISIT, "CONSULTATION", "CREDIT", ts("2026-09-16 11:19:50")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
    }

    @Test
    public void consultationPending_isBlocked() {
        dao.add(record(1, PATIENT, VISIT, "CONSULTATION", "PENDING", ts("2026-09-16 11:15:25")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(false));
    }

    @Test
    public void olderConsultationPending_newerAllCredit_isAllowed() {
        dao.add(record(1, PATIENT, VISIT, "CONSULTATION", "PENDING", ts("2026-09-16 11:15:25")));
        dao.add(record(2, PATIENT, VISIT, "ALL", "CREDIT", ts("2026-09-16 11:19:50")));

        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
        // Public lookup stays exact-service: CONSULTATION is still PENDING.
        assertThat(service.getPaymentStatus(PATIENT, VISIT, "CONSULTATION").getPaymentStatus(), is("PENDING"));
        assertThat(service.getPaymentStatus(PATIENT, VISIT, "CONSULTATION").getServiceType(), is("CONSULTATION"));
    }

    @Test
    public void olderAllCredit_newerConsultationPending_isBlocked() {
        dao.add(record(1, PATIENT, VISIT, "ALL", "CREDIT", ts("2026-09-16 11:15:25")));
        dao.add(record(2, PATIENT, VISIT, "CONSULTATION", "PENDING", ts("2026-09-16 11:19:50")));

        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(false));
    }

    @Test
    public void allPending_isBlocked() {
        dao.add(record(1, PATIENT, VISIT, "ALL", "PENDING", ts("2026-09-16 11:19:50")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(false));
    }

    @Test
    public void allCreditOnAnotherVisit_doesNotAllowCurrentVisit() {
        dao.add(record(1, PATIENT, OTHER_VISIT, "ALL", "CREDIT", ts("2026-09-16 11:19:50")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(false));
    }

    @Test
    public void allCreditOnAnotherPatient_doesNotAllowCurrentPatient() {
        dao.add(record(1, OTHER_PATIENT, VISIT, "ALL", "CREDIT", ts("2026-09-16 11:19:50")));
        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(false));
    }

    @Test
    public void linkedPriorVisitConsultationPaid_allowsCurrentVisit() {
        Patient patient = new Patient();
        patient.setId(18);

        Date switchTime = ts("2026-09-16 12:00:00");
        Visit prior = visit(PRIOR_VISIT, patient, ts("2026-09-16 08:00:00"), switchTime);
        Visit current = visit(VISIT, patient, switchTime, null);
        service.setLinkedVisits(current, prior);

        dao.add(record(1, PATIENT, PRIOR_VISIT, "CONSULTATION", "PAID", ts("2026-09-16 11:15:25")));

        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
        assertThat(service.getPaymentStatus(PATIENT, VISIT, "CONSULTATION").getPaymentStatus(), is("PAID"));
        assertThat(service.getPaymentStatus(PATIENT, VISIT, "CONSULTATION").getVisitId(), is(PRIOR_VISIT));
    }

    @Test
    public void linkedPriorVisitAllCredit_allowsCurrentVisit() {
        Patient patient = new Patient();
        patient.setId(18);

        Date switchTime = ts("2026-09-16 12:00:00");
        Visit prior = visit(PRIOR_VISIT, patient, ts("2026-09-16 08:00:00"), switchTime);
        Visit current = visit(VISIT, patient, switchTime, null);
        service.setLinkedVisits(current, prior);

        dao.add(record(1, PATIENT, PRIOR_VISIT, "ALL", "CREDIT", ts("2026-09-16 11:19:50")));

        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
        // Exact-service lookup still does not treat ALL as CONSULTATION.
        assertThat(service.getPaymentStatus(PATIENT, VISIT, "CONSULTATION"), is(nullValue()));
    }

    @Test
    public void equalTimestamps_higherIdWins() {
        Date sameTs = ts("2026-09-16 11:19:50");
        dao.add(record(1, PATIENT, VISIT, "CONSULTATION", "PENDING", sameTs));
        dao.add(record(2, PATIENT, VISIT, "ALL", "CREDIT", sameTs));

        assertThat(service.isServicePaid(PATIENT, VISIT, "CONSULTATION"), is(true));
    }

    private static OdooBillingPaymentStatus record(Integer id, String patientId, Integer visitId,
            String serviceType, String status, Date syncTimestamp) {
        OdooBillingPaymentStatus record = new OdooBillingPaymentStatus();
        record.setId(id);
        record.setPatientId(patientId);
        record.setVisitId(visitId);
        record.setServiceType(serviceType);
        record.setPaymentStatus(status);
        record.setOdooSyncTimestamp(syncTimestamp);
        record.setVoided((byte) 0);
        return record;
    }

    private static Visit visit(Integer visitId, Patient patient, Date start, Date stop) {
        Visit visit = new Visit();
        visit.setVisitId(visitId);
        visit.setPatient(patient);
        visit.setStartDatetime(start);
        visit.setStopDatetime(stop);
        return visit;
    }

    private static Date ts(String value) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(value);
        }
        catch (ParseException e) {
            throw new IllegalArgumentException(value, e);
        }
    }

    private static class TestableService extends OdooBillingPaymentStatusServiceImpl {
        private final Map<Integer, Visit> visitsById = new HashMap<Integer, Visit>();
        private final List<Visit> patientVisits = new ArrayList<Visit>();

        TestableService(OdooBillingPaymentStatusDao dao) {
            setDao(dao);
        }

        void setLinkedVisits(Visit current, Visit... others) {
            visitsById.clear();
            patientVisits.clear();
            addVisit(current);
            if (others != null) {
                for (Visit other : others) {
                    addVisit(other);
                }
            }
        }

        private void addVisit(Visit visit) {
            visitsById.put(visit.getVisitId(), visit);
            patientVisits.add(visit);
        }

        @Override
        Visit getVisitById(Integer visitId) {
            return visitsById.get(visitId);
        }

        @Override
        List<Visit> getVisitsByPatient(Patient patient) {
            return patientVisits;
        }
    }

    private static class InMemoryBillingDao implements OdooBillingPaymentStatusDao {
        private final List<OdooBillingPaymentStatus> records = new ArrayList<OdooBillingPaymentStatus>();

        void add(OdooBillingPaymentStatus record) {
            records.add(record);
        }

        @Override
        public OdooBillingPaymentStatus saveOrUpdate(OdooBillingPaymentStatus record) {
            records.add(record);
            return record;
        }

        @Override
        public OdooBillingPaymentStatus getById(Integer id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public OdooBillingPaymentStatus getByPatientVisitService(String patientId, Integer visitId,
                String serviceType) {
            OdooBillingPaymentStatus newest = null;
            for (OdooBillingPaymentStatus record : records) {
                if (record.getVoided() != 0) {
                    continue;
                }
                if (!patientId.equals(record.getPatientId()) || !visitId.equals(record.getVisitId())
                        || !serviceType.equals(record.getServiceType())) {
                    continue;
                }
                if (newest == null) {
                    newest = record;
                    continue;
                }
                Date candidateTs = record.getOdooSyncTimestamp();
                Date currentTs = newest.getOdooSyncTimestamp();
                if (candidateTs != null && (currentTs == null || candidateTs.after(currentTs))) {
                    newest = record;
                }
            }
            return newest;
        }

        @Override
        public List<OdooBillingPaymentStatus> getAllByVisit(Integer visitId) {
            List<OdooBillingPaymentStatus> matches = new ArrayList<OdooBillingPaymentStatus>();
            for (OdooBillingPaymentStatus record : records) {
                if (record.getVoided() == 0 && visitId.equals(record.getVisitId())) {
                    matches.add(record);
                }
            }
            return matches;
        }

        @Override
        public List<OdooBillingPaymentStatus> getPendingByVisit(Integer visitId) {
            return Collections.emptyList();
        }

        @Override
        public OdooBillingPaymentStatus getFirstByServiceReferenceId(String serviceReferenceId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public OdooBillingPaymentStatus getLatestByServiceReferenceIdAndStatus(String serviceReferenceId,
                String paymentStatus) {
            throw new UnsupportedOperationException();
        }

        @Override
        public OdooBillingPaymentStatus getLatestByBedId(Integer bedId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<OdooBillingPaymentStatus> getAllBedServiceRecords() {
            return Collections.emptyList();
        }

        @Override
        public OdooBillingPaymentStatus getLatestBedReservationForPatient(String patientId) {
            throw new UnsupportedOperationException();
        }
    }
}

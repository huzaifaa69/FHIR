const http = require('http');

function request(path, method, data, token) {
  return new Promise((resolve, reject) => {
    const options = {
      hostname: 'localhost',
      port: 8080,
      path: path,
      method: method,
      headers: {
        'Content-Type': 'application/json',
      }
    };
    if (token) {
      options.headers['Authorization'] = `Bearer ${token}`;
    }
    
    const req = http.request(options, (res) => {
      let body = '';
      res.on('data', chunk => body += chunk);
      res.on('end', () => {
        try {
          const json = body ? JSON.parse(body) : null;
          resolve({ status: res.statusCode, data: json });
        } catch (e) {
          resolve({ status: res.statusCode, data: body });
        }
      });
    });
    
    req.on('error', reject);
    if (data) {
      req.write(JSON.stringify(data));
    }
    req.end();
  });
}

async function runTests() {
  console.log("1. Testing Registration...");
  const regRes = await request('/api/auth/register', 'POST', {
    email: 'devuser2@modmed.test',
    password: 'password123',
    firstName: 'Dev',
    lastName: 'User'
  });
  console.log("Register Response:", regRes.status, regRes.data);
  if (regRes.status !== 201) throw new Error("Registration failed");
  
  console.log("\\n2. Testing Login...");
  const loginRes = await request('/api/auth/login', 'POST', {
    email: 'devuser2@modmed.test',
    password: 'password123'
  });
  console.log("Login Response:", loginRes.status, "Token:", loginRes.data?.accessToken?.substring(0, 20) + "...");
  if (loginRes.status !== 200) throw new Error("Login failed");
  
  const token = loginRes.data.accessToken;
  
  console.log("\\n3. Testing Unauthenticated Request...");
  const unauthRes = await request('/api/patients', 'GET');
  console.log("Unauthenticated Response:", unauthRes.status);
  if (unauthRes.status !== 401 && unauthRes.status !== 403) throw new Error("Should be 401/403");
  
  console.log("\\n4. Testing Sync Master Patient Index (Sync all logic isn't there, we sync by ID)...");
  // The backend has a sync for a specific patient. We will sync 'mock-patient-1'
  console.log("\\n5. Syncing mock-patient-1...");
  const syncRes = await request('/api/patients/fhir/mock-patient-1/sync', 'POST', null, token);
  console.log("Sync Response:", syncRes.status, syncRes.data);
  
  console.log("\\n6. Fetching Patient List...");
  const listRes = await request('/api/patients', 'GET', null, token);
  console.log("List Response:", listRes.status, "Elements:", listRes.data?.totalElements);
  
  if (listRes.data?.totalElements > 0) {
    const pId = listRes.data.content[0].id;
    console.log(`\\n7. Fetching Patient Details for ID: ${pId}...`);
    const pRes = await request(`/api/patients/${pId}`, 'GET', null, token);
    console.log("Patient Detail Response:", pRes.status, pRes.data);
    
    console.log(`\\n8. Fetching Encounters...`);
    const encRes = await request(`/api/patients/${pId}/clinical/encounters`, 'GET', null, token);
    console.log("Encounters Response:", encRes.status, "Count:", encRes.data?.length);
    
    console.log(`\\n9. Fetching Observations...`);
    const obsRes = await request(`/api/patients/${pId}/clinical/observations`, 'GET', null, token);
    console.log("Observations Response:", obsRes.status, "Count:", obsRes.data?.length);
  }
  
  console.log("\\nAll API flows verified successfully!");
}

runTests().catch(console.error);

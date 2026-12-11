"""Freeze implementation sources and hash every retained publication artifact."""
import hashlib,json,pathlib,subprocess,sys,tarfile,shutil,tomllib,re
root=pathlib.Path(__file__).resolve().parents[2]; out=pathlib.Path(sys.argv[1]).resolve();evm=pathlib.Path(sys.argv[2]).resolve()
coprocessor_root=pathlib.Path(subprocess.run([str(root/'scripts/resolve-prf-coprocessor.sh')],capture_output=True,text=True,check=True).stdout.strip())
for name in ['README.md','protected-capital-release.md','materialize.clj','run-local.sh','report.py','accounting-journal.py','qualify-source.py','package-evidence.py']:
    shutil.copyfile(root/'examples/partial-fill'/name,out/name)
shutil.copyfile(evm/'test/PartialFillControlled.t.sol',out/'PartialFillControlled.t.sol')
if pathlib.Path('/tmp/partial-fill-regression.json').exists() and not (out/'regression-tests.json').exists():shutil.copyfile('/tmp/partial-fill-regression.json',out/'regression-tests.json')
def pinned_git_dependencies():
    text=(root/'deps.edn').read_text()
    dependencies={}
    for alias in ['prf/pro-rata-allocation','prf/canonical']:
        match=re.search(rf'{re.escape(alias)}\s+\{{\s*:git/url\s+"([^"]+)"\s+:git/sha\s+"([0-9a-f]{{40}})"',text)
        if not match: raise SystemExit(f'Missing immutable Git pin for {alias} in deps.edn')
        url,revision=match.groups(); group,artifact=alias.split('/')
        checkout=pathlib.Path.home()/'.gitlibs'/'libs'/group/artifact/revision
        if not checkout.is_dir(): raise SystemExit(f'Missing cached checkout for {alias} at {revision}; resolve deps.edn first')
        actual=subprocess.run(['git','-C',str(checkout),'rev-parse','HEAD'],capture_output=True,text=True,check=True).stdout.strip()
        dirty=subprocess.run(['git','-C',str(checkout),'status','--porcelain'],capture_output=True,text=True,check=True).stdout.strip()
        if actual!=revision or dirty: raise SystemExit(f'Pinned checkout is not clean/exact for {alias}: {actual}; dirty={bool(dirty)}')
        dependencies[alias]={'url':url,'revision':revision,'checkout':checkout}
    return dependencies

def archive(name,base,paths,external_sources=()):
    with tarfile.open(out/name,'w:gz') as tf:
        def include(info):
            excluded={'.git','.jj','target','.cpcache','node_modules','__pycache__'}
            return None if any(x in pathlib.PurePosixPath(info.name).parts for x in excluded) else info
        for relative in paths:
            path=base/relative
            if path.exists(): tf.add(path,arcname=relative,filter=include)
        for archive_root,source_root in external_sources:
            for path in source_root.rglob('*'):
                if path.is_file():
                    arcname=(pathlib.Path(archive_root)/path.relative_to(source_root)).as_posix()
                    tf.add(path,arcname=arcname,recursive=False,filter=include)
pending=['resolver-sim.genesis','resolver-sim.allocation.source-bound-entitlement','resolver-sim.allocation.persisted-statement-admission','resolver-sim.hash.canonical']; source_paths=set()
while pending:
    ns=pending.pop(); relative='framework/src/'+ns.replace('.','/').replace('-','_')+'.clj'; file=root/relative
    if relative in source_paths or not file.exists():continue
    source_paths.add(relative)
    pending.extend(re.findall(r'\bresolver-sim\.[a-zA-Z0-9_.-]+',file.read_text()))
git_dependencies=pinned_git_dependencies()
archive('prf-source.tar.gz',root,sorted(source_paths)+['framework/test/resolver_sim/allocation/source_bound_entitlement_test.clj','deps.edn','config/defaults.edn','config/evidence.json','framework/resources','framework/packages/accounting-reductions','evaluation/conformance','etc/deployments/eae-controlled-entitlement-demo/protocol-genesis-package.edn','examples/partial-fill/README.md','examples/partial-fill/protected-capital-release.md','examples/partial-fill/run-local.sh','examples/partial-fill/materialize.clj','examples/partial-fill/report.py','examples/partial-fill/accounting-journal.py','examples/partial-fill/qualify-source.py','examples/partial-fill/package-evidence.py'],[(f'packages/{alias.split("/")[1]}',dependency['checkout']) for alias,dependency in git_dependencies.items()]+[('prf-coprocessor',coprocessor_root)])
archive('evm-source.tar.gz',evm,['src','test/PartialFillControlled.t.sol','test/fixtures/partial-fill','foundry.toml','remappings.txt','.gitmodules'])
def command(args,cwd=None):
    r=subprocess.run(args,cwd=cwd,capture_output=True,text=True);return r.stdout.strip() or r.stderr.strip()
toolchain={'scope':'local Foundry EVM execution; official SP1 Groth16 verifier; no public-chain transaction','proof_runtime':{'SP1_PROVER':'cpu','RAYON_NUM_THREADS':'8','GOMAXPROCS':'8','GOMEMLIMIT':'20GiB','SP1_WORKER_NUM_CORE_WORKERS':'1','SP1_WORKER_NUM_RECURSION_PROVER_WORKERS':'1','pipeline':'checkpointed SDK compressed/shrink/wrap; fresh native Groth16 FFI process; SDK cryptographic verification'},'rust':command(['rustc','--version']),'cargo':command(['cargo','--version']),'sp1_sdk':next(p['version'] for p in tomllib.loads((coprocessor_root/'Cargo.lock').read_text())['package'] if p['name']=='sp1-sdk'),'prf_coprocessor_revision':command(['git','rev-parse','HEAD'],coprocessor_root),'solc':command(['solc','--version']),'forge':command(['forge','--version']),'evm_base_revision':command(['git','rev-parse','HEAD'],evm),'prf_revision_status':'workspace snapshot; SHA-256 source archives, no usable git revision','git_dependencies':{name:{'url':dependency['url'],'revision':dependency['revision']} for name,dependency in git_dependencies.items()},'dependencies':{name:command(['git','rev-parse','HEAD'],evm/'lib'/name) for name in ['forge-std','openzeppelin-contracts','sp1-contracts']}}
(out/'toolchain.json').write_text(json.dumps(toolchain,indent=2)+'\n')
q=json.loads((out/'qualification.json').read_text());journal=json.loads((out/'accounting-journal.json').read_text());active=set() if q['qualified'] else {'prove.log','recovery-prove.log'};q['availableFiles']=sorted(str(f.relative_to(out)) for f in out.rglob('*') if f.is_file() and f.name not in active and f.name!='manifest.json')+['manifest.json'];(out/'qualification.json').write_text(json.dumps(q,indent=2)+'\n');inputs=[];records=[]
for f in sorted(out.rglob('*')):
    if not f.is_file() or f.name=='manifest.json' or f.name in active:continue
    rel=f.relative_to(out).as_posix()
    item={'path':'evidence/partial-fill/'+rel,'role':'retained qualification/reproduction artifact','sha256':hashlib.sha256(f.read_bytes()).hexdigest()}
    (inputs if rel in ['source.json','policy.json','witness.json','recovery-witness.json','configuration.json','genesis.json','protected-capital-policy.json','funding-attribution.json'] else records).append(item)
manifest={'schema':'prf-demo-manifest.v1','manifest_version':1,'demo':{'id':'partial-fill','page':'/demos/partial-fill','title':'What happens when there isn’t enough?'},'source_repository':'prf-main','subject_revision':{'git_revision':None,'revision_status':'Source snapshots and owning EVM base revision retained in toolchain.json; every artifact hashed.'},'subject':{'question':'Can controlled insufficient capital be divided under a committed policy and withdrawn through a protected route?','scope':q['scope']},'inputs':inputs,'retained_evidence':records,'expected_outputs':{'allocated':[35,21,14],'withdrawn':q['final']['withdrawn'] if q['qualified'] else None,'local_contract_qualification':'pass' if q['qualified'] else 'pending','unmet':[15,9,6],'funded':70,'remaining_funded_liability':0,'protected_reserve_at_allocator_closure':10,'protected_refund_policy':'declared fixture policy attribution to Carol; rights are not independently proven or V2-enforced; no release execution','operation':'allocator Closed; reserve not finally settled','tests_passed':len(q['tests']),'accounting_journal':{'status':'derived scoped event projection; not complete economic accounting or double-entry','path':'evidence/partial-fill/accounting-journal.json','observation_records':len(journal['records']),'projection_sha256':journal['projection_digest']['value'],'primary_evidence':'evidence/partial-fill/accounting-states.json'},'unresolved_restricted_custody':{'amount':10,'location':'reserve custody','proposed_beneficiary':'Carol','attribution':'fixture-declared only','contract_enforced':False,'release_observed':False}},'verification':[{'working_directory':'PRF repository root','command':'SP1_GROTH16_ARTIFACTS=/path/to/installed/circuit PRF_EVM_ROOT=/path/to/prf-evm examples/partial-fill/run-local.sh /new/output-directory','purpose':'Regenerate source, canonical identities, independent projections and real proofs; run actual contract qualification.'},{'working_directory':'website repository root','command':'node scripts/verify-partial-fill.mjs','purpose':'Check published file hashes, cross-language equality, proof identities/public values, retained contract verdicts and links; does not rerun SP1 or EVM proof verification.'},{'working_directory':'website repository root','command':'node scripts/verify-partial-fill-accounting.mjs','purpose':'Reconcile the derived seven-observation journal against retained local EVM state and transfer artifacts.'}],'limitations':q['limitations']}
(out/'manifest.json').write_text(json.dumps(manifest,indent=2)+'\n')
print(f'Packaged {len(inputs)+len(records)} hashed artifacts')
